package com.workspacehub.launcher

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.SizeF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** A widget that an app on this phone offers. */
class PhoneWidget(val info: AppWidgetProviderInfo, val title: String, val app: String, val about: String?, val wide: Int, val high: Int)

/** Hosts other apps' widgets, which Android lets any home screen do. */
class PhoneWidgets(private val context: Context) {
    private val manager = AppWidgetManager.getInstance(context)
    private val density = context.resources.displayMetrics.density
    /** The colors along the sides of each widget, to carry on around it. Null where they can't be read. */
    val edges = mutableStateMapOf<Int, Int?>()
    private val views = HashMap<Int, View>()

    private inner class HubView(context: Context) : AppWidgetHostView(context) {
        override fun updateAppWidget(views: RemoteViews?) {
            super.updateAppWidget(views)
            postDelayed(::look, 250)
        }
        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (changed) postDelayed(::look, 250)
        }
        private fun look() { if (width > 0 && height > 0) edges[appWidgetId] = edgeOf(this) }
    }

    private val host = object : AppWidgetHost(context, HOST) {
        override fun onCreateView(context: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView = HubView(context)
    }

    /** While listening, widgets stay up to date. */
    fun listen(on: Boolean) { runCatching { if (on) host.startListening() else host.stopListening() } }

    /** Every widget on the phone, by app. Runs slowly. */
    fun all(): List<PhoneWidget> = manager.installedProviders.filter { Build.VERSION.SDK_INT < 28 || it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }.map { info ->
        val app = runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(info.provider.packageName, 0)).toString() } }.getOrDefault(info.provider.packageName)
        PhoneWidget(
            info, info.loadLabel(context.packageManager).orEmpty().ifBlank { app }, app, if (Build.VERSION.SDK_INT >= 31) info.loadDescription(context)?.toString() else null,
            (info.minWidth / density).toInt(), (info.minHeight / density).toInt(),
        )
    }.sortedWith(compareBy({ it.app.lowercase() }, { it.title.lowercase() }))

    /** Whether an app offers any. */
    fun any(app: String) = runCatching { manager.installedProviders.any { it.provider.packageName == app } }.getOrDefault(false)

    fun preview(widget: PhoneWidget): Bitmap? = runCatching {
        val picture = widget.info.loadPreviewImage(context, DisplayMetrics.DENSITY_XHIGH) ?: widget.info.loadIcon(context, DisplayMetrics.DENSITY_XHIGH)
        picture.run { val most = 480f / maxOf(intrinsicWidth, intrinsicHeight, 1); toBitmap((intrinsicWidth * most).toInt().coerceAtLeast(1), (intrinsicHeight * most).toInt().coerceAtLeast(1)) }
    }.getOrNull()

    fun infoOf(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun reserve() = host.allocateAppWidgetId()
    fun release(id: Int) { views.remove(id); edges.remove(id); runCatching { host.deleteAppWidgetId(id) } }

    /** Forgets widgets that are no longer anywhere. */
    fun keepOnly(used: Set<Int>) { ((runCatching { host.appWidgetIds.toSet() }.getOrDefault(emptySet())) + views.keys).filter { it !in used }.forEach(::release) }

    /** Whether the widget may be shown without asking. Otherwise [question] makes Android ask. */
    fun bind(id: Int, to: AppWidgetProviderInfo) = runCatching {
        if (to.profile == android.os.Process.myUserHandle()) manager.bindAppWidgetIdIfAllowed(id, to.provider) else manager.bindAppWidgetIdIfAllowed(id, to.profile, to.provider, null)
    }.getOrDefault(false)
    fun question(id: Int, to: AppWidgetProviderInfo): Intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, to.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, to.profile)

    /** Opens the widget's own settings. The answer comes to [Activity.onActivityResult] as [SETTING_UP]. False when it has none or they won't open. */
    fun configure(activity: Activity, id: Int, again: Boolean = false): Boolean {
        val info = infoOf(id) ?: return false
        if (info.configure == null) return false
        val optional = Build.VERSION.SDK_INT >= 28 && info.widgetFeatures.let { it and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0 && it and WIDGET_OPTIONAL != 0 }
        if (optional && !again) return false
        return runCatching { host.startAppWidgetConfigureActivityForResult(activity, id, 0, SETTING_UP, null) }.isSuccess
    }

    fun canConfigure(id: Int) = infoOf(id)?.let { it.configure != null && (Build.VERSION.SDK_INT < 28 || it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0) } == true

    /** The widget itself. One is kept for each, so that turning a page doesn't start it again. */
    fun view(id: Int, activity: Context): View? {
        val info = infoOf(id) ?: return null
        val view = views[id]?.takeIf { it.context === activity } ?: runCatching { host.createView(activity, id, info) }.getOrNull()?.also { it.setPadding(0, 0, 0, 0); views[id] = it } ?: return null
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }
    fun viewOf(id: Int): View? = views[id]
    fun forget(activity: Context) { views.values.removeAll { it.context === activity } }

    /** Tells the app how much room its widget has, in dp, so that it can choose a suitable layout. */
    fun fit(id: Int, width: Int, height: Int) {
        val view = views[id] as? AppWidgetHostView ?: return
        if (view.getTag(R.id.widget_size) == width to height) return
        view.setTag(R.id.widget_size, width to height)
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) view.updateAppWidgetSize(Bundle(), listOf(SizeF(width.toFloat(), height.toFloat())))
            else @Suppress("DEPRECATION") view.updateAppWidgetSize(null, width, height, width, height)
        }
    }

    companion object {
        private const val HOST = 1024
        private const val WIDGET_OPTIONAL = 4 // WIDGET_FEATURE_CONFIGURATION_OPTIONAL, from Android 12.
        const val SETTING_UP = 7041

        /** The color a view has along its sides, or null if it is see-through there or can't be drawn here. */
        fun edgeOf(view: View): Int? = runCatching {
            val wide = 48
            val high = (wide * view.height / view.width).coerceIn(4, 200)
            val small = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
            Canvas(small).run { scale(wide / view.width.toFloat(), high / view.height.toFloat()); view.draw(this) }
            // Not the corners, which are often round.
            val rim = (wide / 4 until wide * 3 / 4).flatMap { listOf(small.getPixel(it, 1), small.getPixel(it, high - 2)) } + (high / 4 until high * 3 / 4).flatMap { listOf(small.getPixel(1, it), small.getPixel(wide - 2, it)) }
            val solid = rim.filter { it ushr 24 > 200 }
            if (solid.size < rim.size / 2) return null
            fun middle(shift: Int) = solid.map { it shr shift and 255 }.sorted()[solid.size / 2]
            (255 shl 24) or (middle(16) shl 16) or (middle(8) shl 8) or middle(0)
        }.getOrNull()

        /** Turns a widget to one color, keeping its light and dark places. */
        fun tint(view: View, color: Int?) {
            if (view.getTag(R.id.widget_tint) == color) return
            view.setTag(R.id.widget_tint, color)
            if (color == null) return view.setLayerType(View.LAYER_TYPE_NONE, null)
            fun row(shift: Int) = (color shr shift and 255) / 255f * 1.15f
            view.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix(FloatArray(20).also { m ->
                    listOf(16, 8, 0).forEachIndexed { i, shift -> val to = row(shift); m[i * 5] = .3f * to; m[i * 5 + 1] = .59f * to; m[i * 5 + 2] = .11f * to }
                    m[18] = 1f
                }))
            })
        }
    }
}

/** Null in tests without widgets. */
val LocalPhoneWidgets = staticCompositionLocalOf<PhoneWidgets?> { null }

/** How a widget of another app lies on its hexagons. [Whole] shows all of it in the largest box inside, [Filled] covers the shape and loses the corners. */
enum class WidgetFit(val title: String) { Whole("Show all of it"), Filled("Fill the whole shape") }

val FieldItem.Widget.phoneId get() = data["id"]?.toIntOrNull()
val FieldItem.Widget.fit get() = if (data["fit"] == WidgetFit.Filled.name) WidgetFit.Filled else WidgetFit.Whole

/** Where the widget goes, in units of the cell radius from the hexagon it is kept at. */
fun FieldItem.Widget.place(): Rect = if (fit == WidgetFit.Filled) joinedOutline(shape.map { it }, Cell(0, 0)).bounds() else contentBox(shape)

/** How large its content is next to its usual size. It shrinks when its box is smaller than it can do with. */
fun FieldItem.Widget.shrink(): Float {
    val box = place()
    val least = minOf(1f, box.width * CELL_DP / (data["wide"]?.toFloatOrNull() ?: 1f), box.height * CELL_DP / (data["high"]?.toFloatOrNull() ?: 1f))
    return (least * (data["scale"]?.toFloatOrNull() ?: 1f)).coerceIn(.25f, 2f)
}

/** A grid cell's radius at normal zoom, in dp. */
const val CELL_DP = 40f

/** The area to start with for a widget that needs [wide] by [high] dp: hexagons in rows, until the largest box inside is close to enough. */
fun shapeFor(wide: Int, high: Int): List<Cell> {
    var best = footprint(2, false)
    for (rows in 1..6) for (width in 2..7) {
        // Every second row is half a hexagon further, so it holds one less.
        val shape = (0 until rows).flatMap { r -> (0 until width - r % 2).map { Cell(it - r / 2, r) } }.let { if (rows > 1 && width == 2 && rows % 2 == 0) it + Cell(1 - rows / 2, rows - 1) else it }.distinct()
        if (!joined(shape.toSet())) continue
        val box = contentBox(shape)
        if (box.width * CELL_DP >= wide * .8f && box.height * CELL_DP >= high * .72f) return shape
        if (shape.size > best.size) best = shape
    }
    return best
}

/** Passes touches on to a widget, whose view lies under the grid that handles them. [map] turns a point on screen into one in the view. */
class Relay(private val view: View, private val map: (Offset) -> Offset) {
    private var began = 0L

    private fun send(action: Int, at: Offset, time: Long = SystemClock.uptimeMillis()) {
        val p = map(at)
        MotionEvent.obtain(began, time, action, p.x, p.y, 0).let { view.dispatchTouchEvent(it); it.recycle() }
    }
    fun begin(at: Offset) { began = SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, at) }
    fun move(at: Offset) = send(MotionEvent.ACTION_MOVE, at)
    fun end(at: Offset) = send(MotionEvent.ACTION_UP, at)
    fun cancel(at: Offset) = send(MotionEvent.ACTION_CANCEL, at)
    fun tap(at: Offset) { begin(at); send(MotionEvent.ACTION_UP, at, began + 40) }

    /** Whether there is a list under this point that can scroll up or down. */
    fun scrolls(at: Offset): Boolean {
        fun under(view: View, x: Float, y: Float): Boolean = view.canScrollVertically(1) || view.canScrollVertically(-1) || view is ViewGroup && (view.childCount - 1 downTo 0).any { i ->
            val child = view.getChildAt(i)
            child.visibility == View.VISIBLE && x in child.left.toFloat()..child.right.toFloat() && y in child.top.toFloat()..child.bottom.toFloat() && under(child, x - child.left + child.scrollX, y - child.top + child.scrollY)
        }
        return map(at).let { under(view, it.x, it.y) }
    }

    companion object { fun mostlyDown(moved: Offset) = abs(moved.y) > abs(moved.x) * 1.2f }
}

/** Every widget of the apps on this phone, to pick one. */
@Composable
fun PhoneWidgetList(widgets: PhoneWidgets, onPick: (PhoneWidget) -> Unit, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    var query by remember { mutableStateOf("") }
    val all by produceState<List<PhoneWidget>?>(null) { value = withContext(Dispatchers.IO) { runCatching { widgets.all() }.getOrDefault(emptyList()) } }
    val colors = MaterialTheme.colorScheme
    val shown = all.orEmpty().filter { it.app.contains(query.trim(), true) || it.title.contains(query.trim(), true) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow("Widgets from your apps", "Back", onBack)
        TextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), placeholder = { Text("Search widgets") }, singleLine = true, shape = CircleShape,
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((app, list) in shown.groupBy { it.app }) {
                item(key = "app $app") { Text(app, Modifier.padding(start = 8.dp, top = 14.dp), colors.primary, style = MaterialTheme.typography.titleSmall) }
                items(list, key = { it.info.provider.flattenToString() + it.info.profile }) { widget ->
                    val picture by produceState<Bitmap?>(null, widget) { value = withContext(Dispatchers.IO) { widgets.preview(widget) } }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainer).clickable(role = Role.Button) { onPick(widget) }.padding(14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(96.dp, 76.dp), Alignment.Center) { picture?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
                        Column(Modifier.weight(1f).heightIn(min = 56.dp), Arrangement.Center) {
                            Text(widget.title, style = MaterialTheme.typography.bodyLarge)
                            widget.about?.let { Text(it, color = colors.onSurfaceVariant, maxLines = 2, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
            if (shown.isEmpty()) item { Text(if (all == null) "Reading your widgets…" else if (query.isBlank()) "No app on this phone offers a widget." else "No widget matches “${query.trim()}”.", Modifier.padding(8.dp), colors.onSurfaceVariant) }
        }
    }
}

/** The widgets that the app with this package offers, in a row along the bottom. */
@Composable
fun WidgetOffer(app: String, name: String, widgets: PhoneWidgets, onPick: (PhoneWidget) -> Unit, onClose: () -> Unit) {
    val all by produceState(emptyList<PhoneWidget>(), app) { value = withContext(Dispatchers.IO) { runCatching { widgets.all().filter { it.info.provider.packageName == app } }.getOrDefault(emptyList()) } }
    val colors = MaterialTheme.colorScheme
    RisingBar(all.takeIf { it.isNotEmpty() }, Modifier.fillMaxWidth()) { list -> androidx.compose.material3.Surface(color = colors.surfaceContainerLow, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.navigationBarsPadding().padding(vertical = 12.dp)) {
            Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Put $name's widgets around it", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                androidx.compose.material3.TextButton(onClose) { Text("Done") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp)) {
                for (widget in list) androidx.compose.runtime.key(widget.info.provider) {
                    val picture by produceState<Bitmap?>(null, widget) { value = withContext(Dispatchers.IO) { widgets.preview(widget) } }
                    Column(Modifier.width(150.dp).clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHigh).clickable(role = Role.Button) { onPick(widget) }.padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        Box(Modifier.height(92.dp).fillMaxWidth(), Alignment.Center) { picture?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
                        Text(widget.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    } }
}
