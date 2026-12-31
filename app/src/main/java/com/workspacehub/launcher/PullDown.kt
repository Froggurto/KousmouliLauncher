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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** The launcher's own pull-down menu: quick buttons as a honeycomb. Notifications stay in Android's own menu: reading them needs access that Play Protect blocks. */
@Composable
fun PullDown(open: Boolean, onClose: () -> Unit, onStart: (Intent, String) -> Unit, onSay: (String) -> Unit) = AnimatedVisibility(
    open, enter = slideInVertically(spring(.82f, 320f)) { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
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
            item {
                Text(
                    "Your notifications are in Android's own menu. Swipe down from the very top of the screen.",
                    Modifier.padding(24.dp), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Android's own volume slider. */
private fun showVolume(context: Context) =
    context.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
