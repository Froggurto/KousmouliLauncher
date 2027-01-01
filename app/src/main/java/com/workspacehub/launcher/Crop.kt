package com.workspacehub.launcher

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Which part of a picture shows: [x] and [y] are how far its middle is from the frame's, in frame heights, and at [zoom] 1 it just
 * covers the frame. It is turned by [turn] degrees and mirrored by [flip].
 */
data class Cut(val x: Float = 0f, val y: Float = 0f, val zoom: Float = 1f, val turn: Float = 0f, val flip: Boolean = false) {
    override fun toString() = "$x $y $zoom $turn $flip"

    /** From the picture's pixels to a frame [width] by [height]. */
    fun matrix(picture: Bitmap, width: Float, height: Float) = Matrix().apply {
        val scale = maxOf(width / picture.width, height / picture.height) * zoom
        setTranslate(-picture.width / 2f, -picture.height / 2f)
        postScale(if (flip) -scale else scale, scale)
        postRotate(turn)
        postTranslate(width / 2 + x * height, height / 2 + y * height)
    }

    /** The part inside a frame [width] by [height]. Where the picture doesn't reach it stays clear. */
    fun of(picture: Bitmap, width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        val soft = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
        android.graphics.Canvas(it).drawBitmap(soft, matrix(soft, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    companion object {
        val ZOOM = .3f..6f
        fun read(text: String?): Cut? = runCatching { text!!.split(' ').let { Cut(it[0].toFloat(), it[1].toFloat(), it[2].toFloat().coerceIn(ZOOM), it[3].toFloat(), it[4] == "true") } }.getOrNull()
    }
}

/** The shape a picture is cut to, [aspect] times as wide as it is high. [outline] has points from 0 to 1, or is null for a plain rectangle. */
class Frame(val aspect: Float, val outline: List<Offset>? = null) {
    /** The size in pixels of what comes out. */
    fun size(high: Int) = (high * aspect).roundToInt().coerceAtLeast(1) to high

    companion object {
        val Hexagon = Frame(1f, HexPlate.outline.map { (it + Offset(1f, 1f)) / 2f })
        /** The hexagons a widget covers. */
        fun of(shape: List<Cell>): Frame {
            val outline = joinedOutline(shape, Cell(0, 0))
            val box = outline.bounds()
            return Frame(box.width / box.height, outline.map { Offset((it.x - box.left) / box.width, (it.y - box.top) / box.height) })
        }
    }
}

fun List<Offset>.bounds() = Rect(minOf { it.x }, minOf { it.y }, maxOf { it.x }, maxOf { it.y })

/** Finds the whole picture that a saved one, by its file name, was cut from. */
val LocalWhole = staticCompositionLocalOf<(String) -> Pair<Bitmap, Cut>?> { { null } }

/** Moves, zooms, turns and mirrors [picture] behind a [frame]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CropDialog(picture: Bitmap, frame: Frame, old: Cut = Cut(), onClose: () -> Unit, onWhole: (() -> Unit)? = null, onDone: (Cut) -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    var cut by remember { mutableStateOf(old) }
    val soft = remember(picture) { if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture }
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.surface) {
        Column(Modifier.safeDrawingPadding()) {
            TitleRow("Crop", "Cancel", onClose)
            fun hole(size: Size): Rect {
                val high = minOf(size.height * .86f, size.width * .86f / frame.aspect)
                return Rect(Offset((size.width - high * frame.aspect) / 2, (size.height - high) / 2), Size(high * frame.aspect, high))
            }
            Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().semantics { contentDescription = "Picture to crop" }.pointerInput(frame) {
                detectTransformGestures { at, pan, zoom, turn ->
                    val hole = hole(Size(size.width.toFloat(), size.height.toFloat()))
                    val high = hole.height
                    val now = cut
                    val by = (now.zoom * zoom).coerceIn(Cut.ZOOM) / now.zoom
                    // What is under the fingers stays there.
                    val from = (at - hole.center) / high
                    val arm = Offset(now.x, now.y) - from
                    val angle = Math.toRadians(turn.toDouble())
                    val (c, s) = cos(angle).toFloat() to sin(angle).toFloat()
                    val to = from + Offset(arm.x * c - arm.y * s, arm.x * s + arm.y * c) * by + pan / high
                    cut = now.copy(x = to.x.coerceIn(-3f, 3f), y = to.y.coerceIn(-3f, 3f), zoom = now.zoom * by, turn = (now.turn + turn + 540) % 360 - 180)
                }
            }) { frame(soft, cut, frame, hole(size)) }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
                Text("Drag to move it. Pinch to zoom, and turn two fingers to rotate.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Text("Zoom, ${(cut.zoom * 100).roundToInt()}%", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Slide(cut.zoom, { cut = cut.copy(zoom = it) }, "Crop zoom", .5f..4f)
                Text("Turn, ${cut.turn.roundToInt()}°", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Slide(cut.turn, { cut = cut.copy(turn = if (it in -3f..3f) 0f else it) }, "Turn", -180f..180f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(cut.flip, { cut = cut.copy(flip = !cut.flip) }, { Text("Mirror") })
                    Chip(false, { cut = cut.copy(turn = (cut.turn + 90 + 540) % 360 - 180) }, { Text("Turn 90°") })
                    // Shows all of it, with the color around it filled in.
                    Chip(false, { cut = cut.copy(x = 0f, y = 0f, zoom = whole(soft, frame, cut.turn)) }, { Text("Fit all of it") })
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    TextButton({ cut = Cut() }, enabled = cut != Cut()) { Text("Start over") }
                    Spacer(Modifier.weight(1f))
                    // Best for a logo with clear corners, which then fits itself and keeps its other options.
                    if (onWhole != null) TextButton(onWhole) { Text("Don't crop") }
                    MainButton({ onDone(cut) }) { Text("Done") }
                }
            }
        }
    }
}

/** The zoom at which all of a turned picture fits the frame. */
private fun whole(picture: Bitmap, frame: Frame, turn: Float): Float {
    val angle = Math.toRadians(turn.toDouble())
    val (c, s) = kotlin.math.abs(cos(angle)).toFloat() to kotlin.math.abs(sin(angle)).toFloat()
    val (w, h) = picture.width * c + picture.height * s to picture.width * s + picture.height * c
    val (wide, high) = frame.aspect to 1f
    // A hexagon has no corners, so a picture needs more room in it.
    val room = if (frame === Frame.Hexagon) .76f else 1f
    return (minOf(wide / w, high / h) * room / maxOf(wide / picture.width, high / picture.height)).coerceIn(Cut.ZOOM)
}

private fun DrawScope.frame(picture: Bitmap, cut: Cut, frame: Frame, hole: Rect) {
    drawIntoCanvas { canvas ->
        val matrix = cut.matrix(picture, hole.width, hole.height).apply { postTranslate(hole.left, hole.top) }
        canvas.nativeCanvas.drawBitmap(picture, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    val edge = Path().apply {
        if (frame.outline == null) addRect(hole) else {
            frame.outline.forEachIndexed { i, p -> val (x, y) = hole.left + p.x * hole.width to hole.top + p.y * hole.height; if (i == 0) moveTo(x, y) else lineTo(x, y) }
            close()
        }
    }
    drawPath(Path().apply { addRect(Rect(Offset.Zero, size)); addPath(edge); fillType = PathFillType.EvenOdd }, Color.Black.copy(alpha = .66f))
    drawPath(edge, Color.White, style = Stroke(2.dp.toPx()))
}

/** Picks a picture and has it cropped. */
class Cropper(val pick: () -> Unit, /** Crops a picture that is already there, starting from how it was cropped before. */ val again: (Bitmap, Cut) -> Unit)

/** [onPicked] gets the cropped picture along with the whole one. [note] gets what went wrong, or null. */
@Composable
fun rememberCropper(frame: Frame, high: Int = 640, most: Int = 1440, note: (String?) -> Unit = {}, onPicked: (Picked) -> Unit): Cropper {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Pair<Bitmap, Cut>?>(null) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val picture = withContext(Dispatchers.IO) { readPicture(context, uri, most) }
            note(if (picture == null) "That picture couldn't be read." else null)
            open = picture?.let { it to Cut() }
        }
    }
    open?.let { (picture, cut) ->
        CropDialog(picture, frame, cut, { open = null }, if (frame === Frame.Hexagon) ({ open = null; onPicked(Picked(picture)) }) else null) { to ->
            open = null
            onPicked(frame.size(high).let { (w, h) -> Picked(to.of(picture, w, h), whole = picture, cut = to) })
        }
    }
    return Cropper({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { picture, cut -> open = picture to cut }
}
