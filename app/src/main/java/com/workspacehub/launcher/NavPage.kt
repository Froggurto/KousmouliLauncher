package com.workspacehub.launcher

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.roundToInt

/** Something that a shade or navigation of Kousmouli's own needs to be allowed. */
private class Need(val title: String, val about: String, val glyph: String, val given: (Context) -> Boolean, val ask: (Context) -> Intent, /** Tries it out and says how it went. */ val test: (Context, (String) -> Unit) -> Unit, /** Whether Android may gray it out for apps that didn't come from a store. */ val guarded: Boolean = false)

private fun pageOf(action: String) = { context: Context -> Intent(action, Uri.parse("package:${context.packageName}")) }
private fun listed(context: Context, setting: String, service: Class<*>) = Settings.Secure.getString(context.contentResolver, setting).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == ComponentName(context, service) }

private val needs = listOf(
    Need("Read notifications", "To list them in a shade of its own, and to know what music is playing.", "bell", { listed(it, "enabled_notification_listeners", KousNotices::class.java) }, { Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }, { context, say ->
        val count = runCatching { KousNotices.now?.activeNotifications?.size }.getOrNull()
        val players = runCatching { context.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(context, KousNotices::class.java)).size }.getOrNull()
        say(if (count == null) "Allowed, but Android hasn't started it yet. Try again in a few seconds, or switch it off and on." else "Works: it sees $count ${if (count == 1) "notification" else "notifications"}" + if (players == null) ", but not what is playing." else " and $players ${if (players == 1) "player" else "players"}.")
    }, true),
    Need("Accessibility", "To catch a swipe from the top, and to press Back, Home and Recents for you. It can't read the screen.", "hand-finger", { listed(it, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, KousAccess::class.java) }, { Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) }, { _, say ->
        val service = KousAccess.now
        if (service == null) say("Allowed, but Android hasn't started it yet. Try again in a few seconds, or switch it off and on.")
        else {
            say("Swipe down from the blue strip at the top of the screen…")
            if (!service.catchSwipe { say(if (it) "Works: the swipe was caught before Android's shade." else "No swipe was caught. Either you didn't swipe, or this phone keeps the top for itself.") }) say("This phone doesn't let anything lie over the top of the screen.")
        }
    }, true),
    Need("Show over other apps", "A second way to draw a shade, for phones that limit the first.", "stack-2", { Settings.canDrawOverlays(it) }, pageOf(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), { context, say ->
        val windows = context.getSystemService(android.view.WindowManager::class.java)
        val view = android.view.View(context)
        val params = android.view.WindowManager.LayoutParams(1, 1, android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, KousAccess.FLAGS, android.graphics.PixelFormat.TRANSLUCENT)
        say(if (runCatching { windows.addView(view, params); windows.removeView(view) }.isSuccess) "Works: a window could be shown and taken away." else "This phone refused the window.")
    }),
    Need("Change brightness", "For a brightness slider. Android calls it “Modify system settings”.", "sun", { Settings.System.canWrite(it) }, pageOf(Settings.ACTION_MANAGE_WRITE_SETTINGS), { context, say ->
        // Writes back what is there, so nothing changes.
        val done = runCatching { context.contentResolver.let { Settings.System.putInt(it, Settings.System.SCREEN_BRIGHTNESS, Settings.System.getInt(it, Settings.System.SCREEN_BRIGHTNESS)) } }.getOrDefault(false)
        say(if (done) "Works: brightness could be set. It was left as it is." else "This phone refused to set the brightness.")
    }),
    Need("Do Not Disturb", "For a switch that turns it on and off.", "moon", { it.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted }, { Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }, { context, say ->
        val state = runCatching { context.getSystemService(NotificationManager::class.java).currentInterruptionFilter }.getOrNull()
        say(when (state) { null, NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> "This phone doesn't say whether it is on."; NotificationManager.INTERRUPTION_FILTER_ALL -> "Works: it is off now, and could be turned on."; else -> "Works: it is on now, and could be turned off." })
    }),
)

/** Trying out a shade of Kousmouli's own, and choosing its navigation. */
@Composable
fun NavPage(look: Look, onLook: (Look) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val nav = look.nav
    fun set(to: NavLook) = onLook(look.copy(nav = to))
    /** Counts up whenever you come back from Android's settings, to look again at what is allowed. */
    var seen by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { seen++ }
    val said = remember { mutableStateMapOf<String, String>() }
    val given = remember(seen) { needs.associateWith { need -> runCatching { need.given(context) }.getOrDefault(false) } }
    val askNotice = rememberLauncherForActivityResult(RequestPermission()) { seen++ }
    fun open(intent: Intent) { runCatching { context.startActivity(intent) }.onFailure { Say.show("This phone has no page for that.") } }
    val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), colors.primary, style = MaterialTheme.typography.titleSmall)
    @Composable fun DeedPick(label: String, now: NavDeed, modifier: Modifier = Modifier, then: (NavDeed) -> Unit) = Pick(label, NavDeed.entries.filter { Build.VERSION.SDK_INT >= it.since }, now, { it.title }, modifier, lead = { one -> Glyphs.find(one.glyph)?.let { GlyphIcon(it, 20.dp) } }, onPick = then)

    val here = remember { runCatching { context.packageManager.getServiceInfo(ComponentName(context, KousAccess::class.java), 0) }.isSuccess }
    if (!here) return FormPage("Shade and navigation", onBack) {
        Text("This is in the edition “with navigation”")
        Quiet("It needs Accessibility and access to notifications. Google Play Protect blocks apps that could ask for those when they come from a browser, so the usual edition of Kousmouli leaves them out.")
        Quiet("The other edition is beside this one on the download page. It installs over this one and keeps everything you set up, and you can go back the same way. Play Protect may refuse it when you download it on the phone; Android Studio can install it over a cable.")
        MainButton({ open(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Froggurto/KousmouliLauncher/releases"))) }) { Text("Download page") }
    }
    FormPage("Shade and navigation", onBack, keep = true) {
        Heading("What this phone allows")
        Quiet("Kousmouli's own notification shade doesn't exist yet. This asks for what it would need and tests each part, to see whether it could work here. Android's own shade always stays underneath.")
        for (need in needs) Column(Modifier.fillMaxWidth().clip(CardShape).background(colors.surfaceContainer).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            val on = given[need] == true
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clipHex()) { GlyphBadge(need.glyph) }
                Column(Modifier.weight(1f)) { Text(need.title, style = MaterialTheme.typography.bodyLarge); Text(if (on) "Allowed" else "Not allowed yet", color = if (on) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                HexCheck(on)
            }
            Quiet(need.about)
            Together { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                SideButton({ open(need.ask(context)) }, Modifier.weight(1f)) { Text(if (on) "Take it back" else "Allow it") }
                MainButton({ need.test(context) { said[need.title] = it } }, Modifier.weight(1f), enabled = on) { Text("Test") }
            } }
            said[need.title]?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        if (Build.VERSION.SDK_INT >= 33 && given.any { (need, on) -> need.guarded && !on }) Column(Modifier.fillMaxWidth().clip(CardShape).background(colors.surfaceContainerHighest).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Grayed out?", style = MaterialTheme.typography.bodyLarge)
            Quiet("Android does that for apps that didn't come from a store. Try to switch it on once, then open App info below, press the three dots at the top and choose “Allow restricted settings”. After that it can be switched on.")
            SideButton({ open(info) }) { Text("App info") }
        }
        Quiet("Some banking apps complain while an accessibility service is on.")

        Heading("Navigation")
        val ready = given.any { (need, on) -> on && need.title == "Accessibility" }
        Pick("Get around with", NavMode.entries, nav.mode, { it.title }) { mode ->
            set(nav.copy(mode = mode))
            if (mode != NavMode.Off && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotice.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Quiet(nav.mode.about)
        if (nav.mode == NavMode.Off) return@FormPage
        if (!ready) Text("It shows once Accessibility above is allowed.", color = colors.error)
        Quiet("While it is on, a notification lets you turn it off with one tap. It also turns itself off after a crash.")
        Quiet("Android's own bar stays. It is out of the way most when Android is set to gestures.")
        SideButton({ runCatching { context.startActivity(Intent("com.android.settings.GESTURE_NAVIGATION_SETTINGS")) }.onFailure { open(Intent(Settings.ACTION_DISPLAY_SETTINGS)) } }) { Text("Android's navigation settings") }
        if (nav.mode == NavMode.Buttons) {
            nav.buttons.forEachIndexed { i, button -> Column(Modifier.fillMaxWidth().clip(CardShape).background(colors.surfaceContainer).padding(14.dp), Arrangement.spacedBy(8.dp)) {
                fun put(to: NavButton) = set(nav.copy(buttons = nav.buttons.toMutableList().also { it[i] = to }))
                GlyphSource(button.icon, button.deed.glyph) { put(button.copy(icon = it)) }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    DeedPick("Tap", button.deed, Modifier.weight(1f)) { put(button.copy(deed = it)) }
                    DeedPick("Hold", button.hold, Modifier.weight(1f)) { put(button.copy(hold = it)) }
                }
                Together { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    WordButton({ set(nav.copy(buttons = nav.buttons.toMutableList().also { it.add(i - 1, it.removeAt(i)) })) }, Modifier.weight(1f), enabled = i > 0) { Text("Move left") }
                    WordButton({ set(nav.copy(buttons = nav.buttons.toMutableList().also { it.add(i + 1, it.removeAt(i)) })) }, Modifier.weight(1f), enabled = i < nav.buttons.lastIndex) { Text("Move right") }
                    WordButton({ set(nav.copy(buttons = nav.buttons.filterIndexed { j, _ -> j != i })) }, Modifier.weight(1f), enabled = nav.buttons.size > 1) { Text("Remove") }
                } }
            } }
            if (nav.buttons.size < NavLook.MOST) SideButton({ set(nav.copy(buttons = nav.buttons + NavButton(NavDeed.Notices))) }) { Text("Add a button") }
        } else {
            if (nav.mode == NavMode.Floating) { GlyphSource(nav.icon, "hexagon") { set(nav.copy(icon = it ?: "hexagon")) }; DeedPick("Tap", nav.tap) { set(nav.copy(tap = it)) } } else DeedPick("Tap", nav.tap) { set(nav.copy(tap = it)) }
            DeedPick("Hold", nav.hold) { set(nav.copy(hold = it)) }
            DeedPick("Swipe up", nav.up) { set(nav.copy(up = it)) }
            if (nav.mode == NavMode.Floating) DeedPick("Swipe down", nav.down) { set(nav.copy(down = it)) }
            DeedPick("Swipe left", nav.left) { set(nav.copy(left = it)) }
            DeedPick("Swipe right", nav.right) { set(nav.copy(right = it)) }
        }
        fun dp(value: Float) = "${value.roundToInt()} dp"
        if (nav.mode != NavMode.Gestures) Measure("Size", nav.size, NavLook.SIZE, listOf("Small" to 36f, "Normal" to 44f, "Big" to 56f), "Size of the navigation", ::dp) { set(nav.copy(size = it.roundToInt().toFloat())) }
        if (nav.mode != NavMode.Floating) Measure("Height above the bottom", nav.raise, NavLook.RAISE, listOf("At the bottom" to 0f, "A little" to 16f, "High" to 48f), shown = ::dp) { set(nav.copy(raise = it.roundToInt().toFloat())) }
        Measure("How solid", nav.solid, NavLook.SOLID, listOf("Faint" to .35f, "Half" to .6f, "Normal" to .9f, "Solid" to 1f)) { set(nav.copy(solid = (it * 20).roundToInt() / 20f)) }
        BlendChoice(nav.fill, Blend(Duo.PLATE), null, "Navigation: ", "Color", "Matte black", gradients = false) { set(nav.copy(fill = it)) }
        if (nav.mode != NavMode.Gestures) BlendChoice(nav.ink, Blend((nav.fill ?: Blend(Duo.PLATE)).ink), null, "Drawings: ", "Color of the drawings", "Whatever can be seen", gradients = false) { set(nav.copy(ink = it)) }
    }
}

/** Chooses a drawing. Over other apps there can only be those. */
@Composable
private fun GlyphSource(now: String?, base: String, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(52.dp).clipHex()) { GlyphBadge(now ?: base) }
        WordButton({ open = true }) { Text("Choose an icon") }
        if (now != null && now != base) WordButton({ onPick(null) }) { Text("The usual") }
    }
    if (open) GlyphPicker(now ?: base, { open = false }) { open = false; onPick(it.key) }
}
