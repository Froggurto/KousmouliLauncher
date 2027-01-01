package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.core.graphics.PathParser
import java.time.LocalTime
import kotlin.math.cos
import kotlin.math.sin

/** How WorkspaceHub's own icons are colored. */
enum class SymbolLook(val title: String) { Wallpaper("Match the launcher"), Colorful("A color each"), Dark("White on black"), Light("Black on white") }

/** WorkspaceHub's own icons. [packages] finds the apps they stand for; those without any are only for choosing yourself. */
enum class Symbol(val title: String, val color: Long, packages: String? = null) {
    Calculator("Calculator", 0xFF5B6472, "calculator|calc"),
    Camera("Camera", 0xFF3B4250, "camera|googlecamera"),
    Gallery("Gallery", 0xFF2F8FE0, "gallery|gallery3d|photos"),
    Clock("Clock", 0xFFD9534A, "clock|deskclock|alarmclock|clockpackage"),
    Settings("Settings", 0xFF4A5563, "settings"),
    Files("Files", 0xFFE0A83A, "files|myfiles|filemanager|fileexplorer|documentsui"),
    Phone("Phone", 0xFF2FA866, "phone|dialer|contacts\\.activities\\.dialtactsactivity"),
    Messages("Messages", 0xFF3E8EF0, "messages|messaging|mms"),
    Contacts("Contacts", 0xFF5A7BEF, "contacts"),
    Calendar("Calendar", 0xFFE5674B, "calendar"),
    Notes("Notes", 0xFFD99A26, "notes?|notepad|memo|keep"),
    Recorder("Recorder", 0xFFC94F6D, "recorder|soundrecorder|voicerecorder|voicenote"),
    Weather("Weather", 0xFF35A9C9, "weather|weather2"),
    Mail("Mail", 0xFF7A63E8),
    Browser("Browser", 0xFF2F9E9A),
    Music("Music", 0xFF8B4FE0),
    Play("Play", 0xFFD64545);

    private val match = packages?.let { Regex("(^|\\.)($it)($|\\.)") }

    companion object {
        /** The symbol for an app by its [Tile.iconKey], or null for apps with a brand of their own. */
        fun of(key: String): Symbol? {
            if (key.startsWith("file:") || key.startsWith("chat:")) return null
            val name = key.substringBefore('/').lowercase()
            return entries.firstOrNull { it.match?.containsMatchIn(name) == true }
        }

        fun named(name: String?) = entries.find { it.name == name }
    }
}

/** The background and line color for [symbol] in a certain [look]. */
fun symbolColors(symbol: Symbol, look: SymbolLook, scheme: ColorScheme): Pair<Color, Color> = when (look) {
    SymbolLook.Wallpaper -> scheme.secondaryContainer to scheme.primary
    SymbolLook.Colorful -> Color(symbol.color) to Color.White
    SymbolLook.Dark -> Color(0xFF111316) to Color.White
    SymbolLook.Light -> Color(0xFFF4F5F6) to Color(0xFF16191C)
}

private val handset: Path by lazy {
    PathParser.createPathFromPathData("M6.62,10.79c1.44,2.83 3.76,5.14 6.59,6.59l2.2,-2.2c0.27,-0.27 0.67,-0.36 1.02,-0.24 1.12,0.37 2.33,0.57 3.57,0.57 0.55,0 1,0.45 1,1V20c0,0.55 -0.45,1 -1,1 -9.39,0 -17,-7.61 -17,-17 0,-0.55 0.45,-1 1,-1h3.5c0.55,0 1,0.45 1,1 0,1.25 0.2,2.45 0.57,3.57 0.11,0.35 0.03,0.74 -0.25,1.02l-2.2,2.2z")!!
}

/** Draws [symbol] in white with even, rounded lines, in the middle of a square as wide as a hexagon is tall. Clocks show [time]. */
fun drawSymbol(symbol: Symbol, size: Int, time: LocalTime = LocalTime.now()): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    // From here on it is drawn from -10 to 10 each way.
    canvas.translate(size / 2f, size / 2f)
    (size * .0255f).let { canvas.scale(it, it) }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; style = Paint.Style.STROKE; strokeWidth = 1.7f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 }
    fun box(l: Float, t: Float, r: Float, b: Float, round: Float, paint: Paint = line) = canvas.drawRoundRect(l, t, r, b, round, round, paint)
    fun stroke(vararg at: Float) = canvas.drawPath(Path().apply { moveTo(at[0], at[1]); for (i in 2 until at.size step 2) lineTo(at[i], at[i + 1]) }, line)
    fun dot(x: Float, y: Float, r: Float) = canvas.drawCircle(x, y, r, solid)
    fun ring(x: Float, y: Float, r: Float) = canvas.drawCircle(x, y, r, line)
    when (symbol) {
        Symbol.Calculator -> {
            box(-7.5f, -9.5f, 7.5f, 9.5f, 3f)
            box(-4.3f, -6.3f, 4.3f, -3.1f, 1f, solid)
            for (row in 0..1) for (column in -1..1) if (row == 0 || column < 1) dot(column * 3.5f, .8f + row * 4.2f, 1.15f)
            box(2.35f, 3.85f, 4.65f, 6.15f, 1.15f, solid)
        }
        Symbol.Camera -> {
            canvas.drawPath(Path().apply {
                moveTo(-3.6f, -7.5f); lineTo(3.6f, -7.5f); lineTo(5.2f, -5f); lineTo(7.2f, -5f); quadTo(9.8f, -5f, 9.8f, -2.4f)
                lineTo(9.8f, 4.9f); quadTo(9.8f, 7.5f, 7.2f, 7.5f); lineTo(-7.2f, 7.5f); quadTo(-9.8f, 7.5f, -9.8f, 4.9f)
                lineTo(-9.8f, -2.4f); quadTo(-9.8f, -5f, -7.2f, -5f); lineTo(-5.2f, -5f); close()
            }, line)
            ring(0f, 1.2f, 3.7f)
            dot(6.6f, -2f, .95f)
        }
        Symbol.Gallery -> {
            box(-9f, -8.5f, 9f, 8.5f, 3.4f)
            dot(3.8f, -3.2f, 1.9f)
            stroke(-8.6f, 4.4f, -3.6f, -1f, 1.4f, 4.4f, 3.8f, 2f, 8.6f, 6f)
        }
        Symbol.Clock -> {
            ring(0f, 0f, 9.2f)
            fun hand(turn: Double, reach: Float) = stroke(0f, 0f, (sin(turn) * reach).toFloat(), (-cos(turn) * reach).toFloat())
            hand((time.hour % 12 + time.minute / 60.0) * Math.PI / 6, 4.2f)
            hand(time.minute * Math.PI / 30, 6.4f)
            dot(0f, 0f, 1.2f)
        }
        Symbol.Settings -> {
            ring(0f, 0f, 2.9f)
            // Eight soft teeth around a wheel.
            canvas.drawPath(Path().apply {
                for (i in 0..160) {
                    val turn = i * 2 * Math.PI / 160
                    val reach = 8.1 + 1.5 * (cos(turn * 8) * 1.7).coerceIn(-1.0, 1.0)
                    val x = (sin(turn) * reach).toFloat()
                    val y = (-cos(turn) * reach).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }, line)
        }
        Symbol.Files -> {
            canvas.drawPath(Path().apply {
                moveTo(-9.5f, -4.8f); quadTo(-9.5f, -7.4f, -6.9f, -7.4f); lineTo(-2.6f, -7.4f); lineTo(-.2f, -4.8f); lineTo(6.9f, -4.8f); quadTo(9.5f, -4.8f, 9.5f, -2.2f)
                lineTo(9.5f, 5f); quadTo(9.5f, 7.6f, 6.9f, 7.6f); lineTo(-6.9f, 7.6f); quadTo(-9.5f, 7.6f, -9.5f, 5f); close()
            }, line)
            stroke(-5.4f, 3.6f, 1.6f, 3.6f)
        }
        Symbol.Phone -> { canvas.translate(-12f, -12f); canvas.drawPath(handset, solid) }
        Symbol.Messages -> {
            canvas.drawPath(Path().apply {
                moveTo(-6.2f, -8f); lineTo(6.2f, -8f); quadTo(9.5f, -8f, 9.5f, -4.7f); lineTo(9.5f, 1.7f); quadTo(9.5f, 5f, 6.2f, 5f)
                lineTo(-1.4f, 5f); lineTo(-6f, 8.9f); lineTo(-6f, 5f); quadTo(-9.5f, 5f, -9.5f, 1.7f); lineTo(-9.5f, -4.7f); quadTo(-9.5f, -8f, -6.2f, -8f); close()
            }, line)
            for (i in -1..1) dot(i * 4.1f, -1.5f, 1.15f)
        }
        Symbol.Contacts -> {
            ring(0f, -4.6f, 4.2f)
            canvas.drawPath(Path().apply { moveTo(-8.2f, 8.6f); cubicTo(-8.2f, .6f, 8.2f, .6f, 8.2f, 8.6f); close() }, line)
        }
        Symbol.Calendar -> {
            box(-8.8f, -7.6f, 8.8f, 9f, 3.2f)
            stroke(-8.6f, -2.4f, 8.6f, -2.4f)
            stroke(-4.2f, -9.8f, -4.2f, -6.2f)
            stroke(4.2f, -9.8f, 4.2f, -6.2f)
            box(1.4f, 1.6f, 5.2f, 5.4f, 1f, solid)
        }
        Symbol.Notes -> {
            canvas.drawPath(Path().apply {
                moveTo(-4.8f, -9.3f); lineTo(2.4f, -9.3f); lineTo(7.6f, -4.1f); lineTo(7.6f, 6.5f); quadTo(7.6f, 9.3f, 4.8f, 9.3f)
                lineTo(-4.8f, 9.3f); quadTo(-7.6f, 9.3f, -7.6f, 6.5f); lineTo(-7.6f, -6.5f); quadTo(-7.6f, -9.3f, -4.8f, -9.3f); close()
            }, line)
            stroke(-3.6f, -.6f, 3.6f, -.6f)
            stroke(-3.6f, 3.6f, 1.2f, 3.6f)
        }
        Symbol.Recorder -> listOf(2f, 5.4f, 9f, 3.6f, 7f, 2.6f).forEachIndexed { i, high -> (i * 3.7f - 9.25f).let { stroke(it, -high, it, high) } }
        Symbol.Weather -> {
            canvas.drawArc(RectF(-.4f, -9.2f, 8.4f, -.4f), 195f, 195f, false, line)
            canvas.drawPath(Path().apply {
                moveTo(-5.4f, 7.6f); lineTo(4.6f, 7.6f); cubicTo(9.6f, 7.6f, 9.4f, .6f, 4.6f, .9f); cubicTo(3.4f, -5.6f, -5.4f, -5.2f, -5.6f, .8f); cubicTo(-10.6f, 1f, -10.4f, 7.6f, -5.4f, 7.6f); close()
            }, line)
        }
        Symbol.Mail -> { box(-9.5f, -7f, 9.5f, 7f, 2.8f); stroke(-8.6f, -5.2f, 0f, 1.6f, 8.6f, -5.2f) }
        Symbol.Browser -> {
            ring(0f, 0f, 9.2f)
            canvas.drawOval(-4.2f, -9.2f, 4.2f, 9.2f, line)
            stroke(-9f, 0f, 9f, 0f)
        }
        Symbol.Music -> { stroke(-3.4f, 6f, -3.4f, -6.6f, 7f, -8.6f, 7f, 4f); dot(-5.6f, 6.2f, 2.7f); dot(4.8f, 4.2f, 2.7f) }
        Symbol.Play -> canvas.drawPath(Path().apply { moveTo(-4.8f, -7.4f); lineTo(7.4f, 0f); lineTo(-4.8f, 7.4f); close() }, line)
    }
    return bitmap
}
