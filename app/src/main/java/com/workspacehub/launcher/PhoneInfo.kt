package com.workspacehub.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.CalendarContract.Instances
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/** Reads something again every so often, but only while the launcher is on screen. */
@Composable
fun <T> refreshed(first: T, vararg keys: Any?, wait: () -> Long, read: suspend () -> T): State<T> {
    val owner = LocalLifecycleOwner.current
    return produceState(first, owner, *keys) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = read()
                delay(wait())
            }
        }
    }
}

/** The time, changing on the minute. */
@Composable
fun currentMinute(): State<LocalDateTime> =
    refreshed(LocalDateTime.now(), wait = { 60_000 - System.currentTimeMillis() % 60_000 }) { LocalDateTime.now() }

data class Charge(val percent: Int, val charging: Boolean)

@Composable
fun batteryCharge(): Charge? {
    val context = LocalContext.current
    var charge by remember { mutableStateOf<Charge?>(null) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val full = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0) charge = Charge(level * 100 / full, intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return charge
}

/** The flashlight. Its state is shared, because other apps can switch it too. */
object Torch {
    var on by mutableStateOf(false)
        private set
    private var camera: String? = null

    fun watch(context: Context) {
        if (camera != null) return
        runCatching {
            val manager = context.applicationContext.getSystemService(CameraManager::class.java)
            camera = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it)[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true } ?: return
            manager.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) {
                    if (id == camera) on = enabled
                }
            }, null)
        }
    }

    /** Returns false if this phone has no flashlight or something else is using the camera. */
    fun toggle(context: Context): Boolean {
        watch(context)
        val id = camera ?: return false
        return runCatching { context.getSystemService(CameraManager::class.java).setTorchMode(id, !on) }.isSuccess
    }
}

/** Presses a media button, which Android passes to whichever app played last. */
fun pressMediaKey(context: Context, key: Int) {
    val audio = context.getSystemService(AudioManager::class.java)
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
}

/** Free and total space in bytes. */
fun storageSpace(): Pair<Long, Long> = StatFs(Environment.getDataDirectory().path).let { it.availableBytes to it.totalBytes }

data class Event(val title: String, val start: Long, val allDay: Boolean)

/** The next events in the coming week. Needs calendar permission. */
fun nextEvents(context: Context, limit: Int): List<Event> = runCatching {
    val now = System.currentTimeMillis()
    val address = Instances.CONTENT_URI.buildUpon().appendPath("$now").appendPath("${now + 7 * 86_400_000L}").build()
    val columns = arrayOf(Instances.TITLE, Instances.BEGIN, Instances.ALL_DAY)
    context.contentResolver.query(address, columns, "${Instances.VISIBLE} = 1", null, "${Instances.BEGIN} ASC")!!.use { rows ->
        buildList { while (rows.moveToNext() && size < limit) add(Event(rows.getString(0).orEmpty().ifBlank { "Busy" }, rows.getLong(1), rows.getInt(2) == 1)) }
    }
}.getOrDefault(emptyList())

/** Weather by city name, shared between widgets. */
object WeatherReports {
    sealed interface Report {
        data class Known(val weather: Weather) : Report
        data object NoSuchPlace : Report
        data object Offline : Report
    }

    private val reports = mutableStateMapOf<String, Report>()
    private val fetched = HashMap<String, Long>()

    fun of(city: String): Report? = reports[city]

    suspend fun refresh(city: String) {
        val old = reports[city]
        // Half an hour between looks, or a minute after a failure.
        val age = System.currentTimeMillis() - (fetched[city] ?: 0)
        if (age < if (old is Report.Known) 1_800_000 else 55_000) return
        fetched[city] = System.currentTimeMillis()
        val new = withContext(Dispatchers.IO) {
            runCatching { fetchWeather(city) }.fold({ if (it == null) Report.NoSuchPlace else Report.Known(it) }, { Report.Offline })
        }
        // An old reading beats none while the phone is offline.
        if (new != Report.Offline || old !is Report.Known) reports[city] = new
    }
}
