package com.workspacehub.launcher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Counts your notifications, and only when you press Test. It is here so that you can see whether a notification shade of Kousmouli's own would work on this phone. */
class KousNotices : NotificationListenerService() {
    override fun onListenerConnected() { now = this }
    override fun onListenerDisconnected() { if (now === this) now = null }
    override fun onDestroy() { if (now === this) now = null; super.onDestroy() }

    companion object {
        var now by mutableStateOf<KousNotices?>(null)
            private set
    }
}

/** Presses Back, Home and the like for you, and keeps Kousmouli's own controls for that over other apps. It can't read the screen: its settings ask for no content and it ignores every event. */
class KousAccess : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs by lazy { getSharedPreferences("home", Context.MODE_PRIVATE) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private var shown: View? = null
    private var catcher: View? = null
    private var redraw: Runnable? = null

    override fun onServiceConnected() {
        now = this
        Glyphs.open(assets)
        prefs.registerOnSharedPreferenceChangeListener(this)
        show()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onConfigurationChanged(to: Configuration) { super.onConfigurationChanged(to); show() }

    override fun onDestroy() {
        runCatching { prefs.unregisterOnSharedPreferenceChangeListener(this) }
        main.removeCallbacksAndMessages(null)
        clear()
        stopCatching()
        getSystemService(NotificationManager::class.java)?.cancel(NOTE)
        if (now === this) now = null
        super.onDestroy()
    }

    override fun onSharedPreferenceChanged(from: SharedPreferences?, key: String?) {
        if (key?.startsWith("look.nav.") != true) return
        // A change to the look saves many at once.
        redraw?.let(main::removeCallbacks)
        redraw = Runnable { show() }.also { main.postDelayed(it, 60) }
    }

    private fun clear() { shown?.let { runCatching { windows.removeView(it) } }; shown = null }

    private fun show() {
        clear()
        val look = Look.fromPrefs(prefs)
        val nav = look.nav
        if (nav.mode == NavMode.Off) { getSystemService(NotificationManager::class.java)?.cancel(NOTE); return }
        // Whatever goes wrong here must leave you with Android's own way to get around.
        runCatching {
            val view = NavView(this, nav, look.feel.corner, ::perform) { x, y -> prefs.edit().putFloat("look.nav.x", x).putFloat("look.nav.y", y).apply() }
            windows.addView(view, view.place(windows, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels))
            shown = view
            tell()
        }.onFailure { turnOff(this, "Kousmouli's navigation couldn't be shown, so it was turned off.", it) }
    }

    fun perform(deed: NavDeed): Boolean {
        val code = when (deed) {
            NavDeed.None -> return false
            NavDeed.Back -> GLOBAL_ACTION_BACK
            NavDeed.Home -> GLOBAL_ACTION_HOME
            NavDeed.Recents -> GLOBAL_ACTION_RECENTS
            NavDeed.Notices -> GLOBAL_ACTION_NOTIFICATIONS
            NavDeed.Controls -> GLOBAL_ACTION_QUICK_SETTINGS
            NavDeed.Lock -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_LOCK_SCREEN else return false
            NavDeed.Shot -> if (Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_TAKE_SCREENSHOT else return false
        }
        return performGlobalAction(code)
    }

    /** Lies over the top of the screen for a few seconds to see whether a swipe down from there can be caught before Android's own shade opens. */
    @SuppressLint("ClickableViewAccessibility")
    fun catchSwipe(done: (Boolean) -> Unit): Boolean {
        stopCatching()
        val density = resources.displayMetrics.density
        val view = View(this).apply { setBackgroundColor(Color(0xFF6FB2FF).copy(alpha = .35f).toArgb()) }
        var from = 0f
        var over = false
        fun end(caught: Boolean) { if (over) return; over = true; stopCatching(); done(caught) }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> from = event.rawY
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (event.rawY - from > 60 * density) end(true)
            }
            true
        }
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, (40 * density).roundToInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, FLAGS, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP }
        return runCatching { windows.addView(view, params) }.isSuccess.also { if (it) { catcher = view; main.postDelayed({ end(false) }, CATCH_MS) } }
    }

    private fun stopCatching() { catcher?.let { runCatching { windows.removeView(it) } }; catcher = null }

    /** A notification that stays, with a way out on it. */
    private fun tell() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Kousmouli's navigation", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val off = PendingIntent.getBroadcast(this, 1, Intent(this, NavOff::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            manager.notify(NOTE, Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_launcher_mono).setContentTitle("Kousmouli's navigation is on").setContentText("Tap to turn it off and use Android's.").setOngoing(true).setContentIntent(off)
                .addAction(Notification.Action.Builder(null, "Turn off", off).build()).build())
        }
    }

    companion object {
        const val CATCH_MS = 9_000L
        private const val CHANNEL = "navigation"
        private const val NOTE = 7
        const val FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        /** The service while Android has it running. */
        var now by mutableStateOf<KousAccess?>(null)
            private set

        /** Goes back to Android's own navigation, at once and for good. Called while crashing too, so it never throws. */
        fun turnOff(context: Context, why: String? = null, error: Throwable? = null) {
            runCatching {
                val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)
                if (prefs.getString(NavLook.MODE, NavMode.Off.name) == NavMode.Off.name) return
                @SuppressLint("ApplySharedPref") // The process may be about to end.
                prefs.edit().putString(NavLook.MODE, NavMode.Off.name).commit()
                if (why != null) CrashLog(context).add(why, CrashLog.about(context) + "\n\n" + error?.stackTraceToString().orEmpty())
            }
        }
    }
}

/** The way out on the notification. */
class NavOff : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = KousAccess.turnOff(context)
}

/** Kousmouli's own back, home and recents, drawn over other apps. [onPlace] gets where the floating one was dragged to. */
@SuppressLint("ViewConstructor")
private class NavView(context: Context, private val nav: NavLook, private val corner: Float, private val perform: (NavDeed) -> Boolean, private val onPlace: (Float, Float) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val high = nav.size * density
    private val floating = nav.mode == NavMode.Floating
    private val strip = nav.mode == NavMode.Gestures
    private val buttons = if (nav.mode == NavMode.Buttons) nav.buttons else listOf(NavButton(nav.tap, nav.hold, nav.icon))
    private val fill = nav.fill ?: Blend(Duo.PLATE)
    private val ink = (nav.ink?.middle ?: fill.solid.ink).toArgb()
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density * 1.2f; color = Color.White.copy(alpha = .35f).toArgb() }
    private val drawn = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN) }
    private val pictures = buttons.map { button -> Glyphs.find(button.glyph)?.let { drawGlyph(it, (high * .5f).roundToInt().coerceAtLeast(8), fit = .96f) } }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val path = Path()
    private var pressed = -1
    private var startX = 0f; private var startY = 0f
    private var held = false; private var dragging = false
    private var fromX = 0; private var fromY = 0
    private var windows: WindowManager? = null
    private var wide = 0; private var tall = 0
    private val holding = Runnable { hold() }

    init { alpha = nav.solid; contentDescription = "Kousmouli navigation"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    fun place(windows: WindowManager, screenWide: Int, screenTall: Int): WindowManager.LayoutParams {
        this.windows = windows; wide = screenWide; tall = screenTall
        val depth = high * .12f
        val (w, h) = when { floating -> high to high + depth; strip -> screenWide * .5f to 18 * density; else -> buttons.size * high * 1.9f to high + depth }
        return WindowManager.LayoutParams(w.roundToInt(), h.roundToInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, KousAccess.FLAGS, PixelFormat.TRANSLUCENT).apply {
            if (floating) { gravity = Gravity.TOP or Gravity.START; x = ((screenWide - w) * nav.x).roundToInt(); y = ((screenTall - h) * nav.y).roundToInt() }
            else { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = ((nav.raise + if (strip) 22 else 4) * density).roundToInt() }
        }
    }

    private fun hex(x: Float, y: Float, r: Float) = path.apply { rewind(); HexPlate.outline(corner).forEachIndexed { i, p -> if (i == 0) moveTo(x + p.x * r, y + p.y * r) else lineTo(x + p.x * r, y + p.y * r) }; close() }

    override fun onDraw(canvas: Canvas) {
        if (strip) {
            val size = androidx.compose.ui.geometry.Size(width.toFloat(), 7 * density)
            val bar = longHex(size, size.height / 2, 1f, corner)
            canvas.save(); canvas.translate(0f, (height - size.height) / 2)
            face.color = fill.middle.toArgb()
            canvas.drawPath(bar.asAndroidPath(), face)
            canvas.drawPath(bar.asAndroidPath(), line)
            canvas.restore()
            return
        }
        val r = high / 2 * .96f
        val depth = high * .1f
        for (i in buttons.indices) {
            val x = width * (i + .5f) / buttons.size
            val y = high / 2 + if (pressed == i) depth * .8f else 0f
            face.shader = null
            face.color = lerp(fill.middle, Color.Black, .5f).toArgb()
            canvas.drawPath(hex(x, high / 2 + depth, r), face)
            face.color = (if (pressed == i) lerp(fill.middle, Color.White, .16f) else fill.middle).toArgb()
            canvas.drawPath(hex(x, y, r), face)
            canvas.drawPath(path, line)
            pictures[i]?.let { canvas.drawBitmap(it, x - it.width / 2f, y - it.height / 2f, drawn) }
        }
    }

    private fun hold() {
        if (pressed < 0) return
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // The floating one can still be dragged from here, so it waits for the finger to leave.
        if (!floating) { perform(buttons.getOrNull(pressed)?.hold ?: NavDeed.None); pressed = -1; invalidate() }
    }

    override fun performClick(): Boolean { super.performClick(); return buttons.firstOrNull()?.let { perform(it.deed) } ?: false }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dx = event.rawX - startX
        val dy = event.rawY - startY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX; startY = event.rawY
                held = false; dragging = false
                pressed = if (strip) 0 else (event.x / width * buttons.size).toInt().coerceIn(buttons.indices)
                (layoutParams as WindowManager.LayoutParams).let { fromX = it.x; fromY = it.y }
                postDelayed(holding, ViewConfiguration.getLongPressTimeout().toLong())
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (hypot(dx, dy) > slop) {
                removeCallbacks(holding)
                if (floating && held) {
                    dragging = true
                    val to = (layoutParams as WindowManager.LayoutParams).apply { x = (fromX + dx).roundToInt().coerceIn(0, maxOf(0, wide - width)); y = (fromY + dy).roundToInt().coerceIn(0, maxOf(0, tall - height)) }
                    runCatching { windows?.updateViewLayout(this, to) }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holding)
                val at = pressed
                pressed = -1
                invalidate()
                if (at < 0) return true
                val swiped = hypot(dx, dy) > maxOf(slop * 1.5f, 20 * density)
                when {
                    dragging -> (layoutParams as WindowManager.LayoutParams).let { onPlace(it.x / maxOf(1f, (wide - width).toFloat()), it.y / maxOf(1f, (tall - height).toFloat())) }
                    (floating || strip) && swiped -> perform(if (abs(dx) > abs(dy)) (if (dx < 0) nav.left else nav.right) else if (dy < 0) nav.up else nav.down)
                    swiped -> Unit
                    held -> perform(buttons[at].hold)
                    else -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); perform(buttons[at].deed) }
                }
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(holding); pressed = -1; invalidate() }
        }
        return true
    }
}
