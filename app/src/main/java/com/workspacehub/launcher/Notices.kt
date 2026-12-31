package com.workspacehub.launcher

import android.app.ActivityOptions
import android.app.Notification
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat

/** One notification, as the pull-down menu shows it. */
data class Notice(val key: String, val from: String, val title: String, val text: String, val time: Long, val clearable: Boolean)

/** The notifications on the phone right now. They are only ever kept in memory. */
object Notices {
    var all by mutableStateOf<List<Notice>>(emptyList())
    internal var service: NoticeService? = null

    fun allowed(context: Context) = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    @Suppress("DEPRECATION") // The newer choices only exist on newer phones.
    /** Opens what a notification points at. Returns false if it points at nothing. */
    fun open(notice: Notice): Boolean = runCatching {
        val found = service!!.activeNotifications.first { it.key == notice.key }
        val options = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
        found.notification.contentIntent!!.send(service, 0, null, null, null, null, options)
        if (found.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) dismiss(notice)
    }.isSuccess

    fun dismiss(notice: Notice) {
        runCatching { service?.cancelNotification(notice.key) }
    }

    fun clear() {
        runCatching { service?.cancelAllNotifications() }
    }
}

/** Android runs this once you allow notification access. */
class NoticeService : NotificationListenerService() {
    override fun onListenerConnected() {
        Notices.service = this
        update()
    }

    override fun onListenerDisconnected() {
        Notices.service = null
        Notices.all = emptyList()
    }

    override fun onNotificationPosted(posted: StatusBarNotification) = update()
    override fun onNotificationRemoved(removed: StatusBarNotification) = update()

    private fun update() {
        val order = runCatching { currentRanking.orderedKeys.withIndex().associate { it.value to it.index } }.getOrDefault(emptyMap())
        Notices.all = runCatching { activeNotifications.orEmpty().toList() }.getOrDefault(emptyList())
            // A group's summary repeats what its members say.
            .filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .sortedBy { order[it.key] ?: Int.MAX_VALUE }
            .mapNotNull { sent ->
                val words = sent.notification.extras
                val title = words.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (words.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: words.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                if (title.isBlank() && text.isBlank()) null else Notice(sent.key, sent.packageName, title, text, sent.postTime, sent.isClearable)
            }
    }
}
