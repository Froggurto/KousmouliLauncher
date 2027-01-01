package com.workspacehub.launcher

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import java.io.File

/** When each part of the launcher last showed that it works. Times are in milliseconds of being awake. */
class Pulse {
    /** Answers touches. */
    @Volatile var main = 0L
    /** Gets new pictures on the screen. */
    @Volatile var frame = 0L
    /** Runs animations and redraws what changed. */
    @Volatile var page = 0L
    /** Only while the launcher is in front: Android slows it down behind other apps. */
    @Volatile var watching = false
        private set

    fun begin(now: Long) {
        main = now; frame = now; page = now
        watching = true
    }

    fun end() { watching = false }

    /** What has stopped for too long, or null if all is well. */
    fun stuck(now: Long): String? = when {
        !watching -> null
        now - main > PATIENCE -> "The launcher stopped responding"
        now - frame > PATIENCE -> "The screen stopped updating"
        now - page > PATIENCE + 2_000 -> "Animations stopped"
        else -> null
    }

    companion object { const val PATIENCE = 6_000L }
}

/**
 * Notices when the launcher freezes, from a thread of its own. It writes that down and opens [RescueActivity],
 * which runs in a separate process and so still works.
 */
object Watchdog {
    val pulse = Pulse()
    /** Whether to offer help, from Settings. Freezes are written down either way. */
    @Volatile var asks = true

    fun start(app: Application, log: CrashLog) {
        val main = Handler(Looper.getMainLooper())
        Thread({
            var last = SystemClock.uptimeMillis()
            var reported = false
            while (true) {
                try { Thread.sleep(1_000) } catch (_: InterruptedException) { return@Thread }
                val now = SystemClock.uptimeMillis()
                // If this thread was held up too, the whole phone was busy, not the launcher.
                if (now - last > 3_000 && pulse.watching) pulse.begin(now)
                last = now
                main.post {
                    pulse.main = SystemClock.uptimeMillis()
                    Choreographer.getInstance().postFrameCallback { pulse.frame = SystemClock.uptimeMillis() }
                }
                val stuck = pulse.stuck(now)
                if (stuck == null) reported = false
                else if (!reported) {
                    reported = true
                    log.add(stuck, CrashLog.about(app) + "\n\n" + stacks())
                    if (asks) runCatching {
                        app.startActivity(Intent(app, RescueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(RescueActivity.STUCK, stuck).putExtra(RescueActivity.PID, Process.myPid()))
                    }
                }
            }
        }, "watchdog").apply { isDaemon = true }.start()
    }

    /** What every thread is doing, the main one first. */
    private fun stacks(): String {
        val main = Looper.getMainLooper().thread
        return (listOf(main to main.stackTrace) + Thread.getAllStackTraces().filter { (thread, trace) -> thread != main && trace.isNotEmpty() }.toList())
            .joinToString("\n\n") { (thread, trace) -> "${thread.name} (${thread.state})\n" + trace.joinToString("\n") { "    at $it" } }
    }
}

class HubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The rescue window has its own process, which needs none of this.
        if (processName() != packageName) return
        val log = CrashLog(this)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            log.add("The launcher crashed: ${error.javaClass.simpleName}", CrashLog.about(this) + "\nThread: ${thread.name}\n\n" + error.stackTraceToString())
            // Nobody should be stuck behind controls that just crashed.
            KousAccess.turnOff(this, "Kousmouli's navigation was turned off after a crash")
            before?.uncaughtException(thread, error)
        }
        Watchdog.asks = Look.fromPrefs(getSharedPreferences("home", Context.MODE_PRIVATE)).watch
        Watchdog.start(this, log)
        Thread { log.addFromAndroid(this) }.start()
    }

    private fun processName() = if (Build.VERSION.SDK_INT >= 28) getProcessName() else runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ') }.getOrDefault(packageName)
}
