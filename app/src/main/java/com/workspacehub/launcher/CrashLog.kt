package com.workspacehub.launcher

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.DateFormat
import java.util.Date

/** What went wrong, and when. [details] say where in the program it was. */
data class Trouble(val at: Long, val title: String, val details: String) {
    val whole get() = "$title\n${DateFormat.getDateTimeInstance().format(Date(at))}\n$details"
}

/** Keeps crashes and freezes on the phone, one file each, until you clear them. Nothing is sent anywhere. */
class CrashLog(private val folder: File) {
    constructor(context: Context) : this(File(context.filesDir, "troubles"))

    /** Called while the launcher is crashing, so it must never throw. */
    fun add(title: String, details: String, at: Long = System.currentTimeMillis()) = runCatching {
        folder.mkdirs()
        File(folder, "$at.txt").writeText(title.replace('\n', ' ') + "\n" + details.take(LONGEST))
        folder.listFiles().orEmpty().sortedByDescending { it.name }.drop(MOST).forEach { it.delete() }
    }.isSuccess

    /** The newest first. */
    fun all(): List<Trouble> = folder.listFiles().orEmpty().mapNotNull { file ->
        val at = file.nameWithoutExtension.toLongOrNull() ?: return@mapNotNull null
        runCatching { file.readText() }.getOrNull()?.let { Trouble(at, it.substringBefore('\n'), it.substringAfter('\n', "")) }
    }.sortedByDescending { it.at }

    fun clear() { folder.listFiles()?.forEach { it.delete() } }

    /** Adds what only Android noticed since last time: freezes it ended itself, and crashes outside Kotlin. */
    fun addFromAndroid(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val prefs = context.getSharedPreferences("troubles", Context.MODE_PRIVATE)
        val seen = prefs.getLong("seen", 0)
        val exits = runCatching { context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 12) }.getOrNull().orEmpty().filter { it.timestamp > seen }
        for (exit in exits) {
            val title = when (exit.reason) {
                ApplicationExitInfo.REASON_ANR -> "Android closed the launcher because it stopped responding"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "The launcher crashed inside Android's own code"
                else -> continue
            }
            val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR) runCatching { exit.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty() else ""
            add(title, "${about(context)}\n${exit.description.orEmpty()}\n$trace", exit.timestamp)
        }
        exits.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong("seen", it).apply() }
    }

    companion object {
        private const val MOST = 30
        private const val LONGEST = 60_000

        /** What is needed to make sense of a report. */
        fun about(context: Context): String {
            val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
            return "WorkspaceHub $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}"
        }
    }
}

/** Lists what went wrong, to read, copy or share. */
@Composable
fun CrashLogPage(log: CrashLog, onBack: () -> Unit) {
    val context = LocalContext.current
    var troubles by remember { mutableStateOf(log.all()) }
    var open by remember { mutableStateOf<Long?>(null) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    fun text() = troubles.joinToString("\n\n--------\n\n") { it.whole }.take(100_000)
    FormPage("Crash log", onBack, keep = true) {
        Text(if (troubles.isEmpty()) "Nothing has gone wrong since the log was last cleared." else "This stays on your phone. A report can mention things you were using, so look through it before you share it.", color = quiet)
        if (troubles.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton({
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "WorkspaceHub crash log").putExtra(Intent.EXTRA_TEXT, text())
                runCatching { context.startActivity(Intent.createChooser(send, "Share the crash log")) }
            }) { Text("Share") }
            SideButton({ context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Crash log", text())) }) { Text("Copy") }
            TextButton({ log.clear(); troubles = log.all() }) { Text("Clear") }
        }
        for (trouble in troubles) Column(Modifier.fillMaxWidth().clickable { open = if (open == trouble.at) null else trouble.at }.padding(vertical = 8.dp)) {
            Text(trouble.title)
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(trouble.at)), color = quiet, style = MaterialTheme.typography.bodySmall)
            if (open == trouble.at) SelectionContainer {
                Text(trouble.details.take(12_000), Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 14.sp, softWrap = false)
            }
        }
    }
}
