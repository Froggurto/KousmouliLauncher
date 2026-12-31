package com.workspacehub.launcher

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.format.DateTimeFormatter

private class Quick(val icon: Int, val name: String, val run: () -> Unit)

/** Calls [onPull] once a finger has moved down far enough. */
fun Modifier.pullsDown(onPull: () -> Unit) = pointerInput(Unit) {
    var moved = 0f
    detectVerticalDragGestures(onDragStart = { moved = 0f }) { _, by ->
        val before = moved
        moved += by
        if (before < 24.dp.toPx() && moved >= 24.dp.toPx()) onPull()
    }
}

/** The launcher's own pull-down menu: quick buttons as a honeycomb, then your notifications. */
@Composable
fun PullDown(open: Boolean, apps: List<AppEntry>?, onClose: () -> Unit, onStart: (Intent, String) -> Unit, onSay: (String) -> Unit) = AnimatedVisibility(
    open, enter = slideInVertically(spring(.82f, 320f)) { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var allowed by remember { mutableStateOf(Notices.allowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = Notices.allowed(context)
        onPauseOrDispose { }
    }
    val now by currentMinute()
    fun settings(name: String, action: String) = onStart(Intent(action), "$name settings couldn't be opened.")
    fun media(key: Int) = pressMediaKey(context, key)
    LaunchedEffect(Unit) { Torch.watch(context) }
    val playing by refreshed(false, wait = { 1_500 }) { context.getSystemService(AudioManager::class.java).isMusicActive }
    val rows = listOf(
        listOf(
            Quick(R.drawable.ic_wifi, "Internet") { settings("Internet", if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS) },
            Quick(R.drawable.ic_bluetooth, "Bluetooth") { settings("Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS) },
            Quick(R.drawable.ic_torch, "Flashlight") { if (!Torch.toggle(context)) onSay("The flashlight isn't available right now.") },
            Quick(R.drawable.ic_volume, "Sound") { showVolume(context) },
        ),
        listOf(
            Quick(R.drawable.ic_previous, "Previous") { media(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
            Quick(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "Pause" else "Play") { media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
            Quick(R.drawable.ic_next, "Next") { media(KeyEvent.KEYCODE_MEDIA_NEXT) },
        ),
        listOf(
            Quick(R.drawable.ic_sun, "Display") { settings("Display", Settings.ACTION_DISPLAY_SETTINGS) },
            Quick(R.drawable.ic_moon, "Quiet") { settings("Do Not Disturb", "android.settings.ZEN_MODE_SETTINGS") },
            Quick(R.drawable.ic_battery, "Battery") { settings("Battery", Intent.ACTION_POWER_USAGE_SUMMARY) },
            Quick(R.drawable.ic_nut, "Settings") { settings("The phone's", Settings.ACTION_SETTINGS) },
        ),
    )

    Surface(Modifier.fillMaxSize(), color = Color(0xF5080A0D)) {
        LazyColumn(Modifier.fillMaxSize().systemBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(now.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm")), fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Light)
                        Text(
                            now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")) + batteryCharge()?.let { ", battery ${it.percent}%" }.orEmpty(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), "Close") }
                }
            }
            item {
                Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy((-13).dp), Alignment.CenterHorizontally) {
                    for (row in rows) Row(Modifier, Arrangement.spacedBy(3.dp)) {
                        for (quick in row) HexButton(quick.icon, quick.name, 44, if (quick.name == "Flashlight" && Torch.on) Color(0xFFF2C84B) else Color(0xFF2B323B), caption = true, onClick = quick.run)
                    }
                }
            }
            if (!allowed) item {
                Column(Modifier.padding(24.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Show notifications here", style = MaterialTheme.typography.titleMedium)
                    Text("Turn on notification access for WorkspaceHub. They stay on this phone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ settings("Notification access", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) { Text("Turn on") }
                    if (Build.VERSION.SDK_INT >= 33) {
                        Text(
                            "If Android calls it a restricted setting, open App info, tap the three dots at the top, choose \"Allow restricted settings\" and try again.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton({
                            onStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)), "App info couldn't be opened.")
                        }) { Text("App info") }
                    }
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (Notices.all.isEmpty()) "No notifications" else "Notifications", Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant)
                        if (Notices.all.any { it.clearable }) TextButton(Notices::clear) { Text("Clear all") }
                    }
                }
                items(Notices.all, key = { it.key }) { notice ->
                    NoticeRow(notice, apps?.find { it.key.startsWith(notice.from + "/") }) { if (Notices.open(notice)) onClose() else onSay("That notification doesn't open anything.") }
                }
            }
        }
    }
}

@Composable
private fun NoticeRow(notice: Notice, app: AppEntry?, onOpen: () -> Unit) = Row(
    Modifier.clickable(role = Role.Button, onClick = onOpen).fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    HexBadge(app?.icon, app?.label ?: notice.from.substringAfterLast('.'), Color(0xFF2B323B), 44)
    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
        if (notice.title.isNotBlank()) Text(notice.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        if (notice.text.isNotBlank()) Text(notice.text, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
    if (notice.clearable) IconButton({ Notices.dismiss(notice) }) { Icon(painterResource(R.drawable.ic_close), "Dismiss", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** Android's own volume slider. */
private fun showVolume(context: Context) =
    context.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
