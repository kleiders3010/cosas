package com.jurisgames.cosas

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.jurisgames.cosas.ui.ReminderPrefs
import com.jurisgames.cosas.ui.warrantyNote
import com.jurisgames.cosas.ui.warrantyDue
import com.jurisgames.cosas.ui.warrantyMark
import com.jurisgames.cosas.ui.tr
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The daily reminder (from Ciclo's reminders): one alarm a day at the chosen time, no exact-alarm permission (a
 * 10-minute window). When it rings, every home is read on the phone and one notification says what is late or due
 * today; on a day with nothing due nothing is posted. What was posted is remembered by day, so it comes once.
 */
object Reminders {
    private const val CHANNEL = "reminders"

    /** The next time the daily reminder rings after `now` (today's time if still ahead, else tomorrow's). */
    fun nextAt(p: ReminderPrefs, now: LocalDateTime): LocalDateTime? {
        if (!p.daily) return null
        val today = now.toLocalDate().atStartOfDay().plusMinutes(p.at.toLong())
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    private fun node(ctx: Context) = (ctx.applicationContext as TasksApplication).node

    private fun intent(ctx: Context) = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Set the alarm for the next reminder (or none). Called at start, after each change and after each alarm. */
    fun schedule(ctx: Context) = runCatching {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(intent(ctx))
        val p = ReminderPrefs.read(node(ctx).dataDir())
        val next = nextAt(p, LocalDateTime.now()) ?: return@runCatching
        val ms = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().coerceAtLeast(System.currentTimeMillis() + 1000)
        am.setWindow(AlarmManager.RTC_WAKEUP, ms, 10 * 60_000L, intent(ctx))
    }

    /** An alarm went off: post today's summary (once a day, only when something is due), then set the next one. */
    fun fire(ctx: Context) {
        runCatching {
            val node = node(ctx)
            val p = ReminderPrefs.read(node.dataDir())
            if (!p.daily) return@runCatching
            val today = LocalDate.now().toString()
            val posted = ctx.getSharedPreferences("reminders-posted", Context.MODE_PRIVATE)
            if (posted.getString("daily", "") == today) return@runCatching
            // Cosas: warranties at their month, week or last-day mark not yet posted, from every home (none: no
            // reminder). Marks are remembered per thing and warranty date, so a missed morning is caught up.
            val day = LocalDate.now()
            val marks = ctx.getSharedPreferences("warranty-marks", Context.MODE_PRIVATE)
            val hits = node.lists().flatMap { l ->
                runCatching {
                    node.warrantySoon(l.id, today, day.plusDays(30).toString()).mapNotNull { t ->
                        val key = "${l.id}/${t.id}/${t.warranty}"
                        val was = if (marks.contains(key)) marks.getInt(key, -1) else null
                        if (warrantyDue(t.warranty, day, was)) Triple(key, warrantyMark(t.warranty, day)!!, t.name to t.warranty) else null
                    }
                }.getOrDefault(emptyList())
            }
            val text = warrantyNote(hits.map { it.third }) ?: return@runCatching
            posted.edit().putString("daily", today).apply()
            marks.edit().apply { hits.forEach { putInt(it.first, it.second) } }.apply()
            post(ctx, text)
        }
        schedule(ctx)
    }

    private fun post(ctx: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Reminders"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // on the lock screen only "Cosas reminder": nothing about the home shows before the phone is unlocked
        val public = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(tr("Cosas reminder")).build()
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Cosas")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify("rem:daily".hashCode(), n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED -> Reminders.schedule(ctx)
                    else -> Reminders.fire(ctx)
                }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
