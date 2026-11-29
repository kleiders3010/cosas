package com.jurisgames.raices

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
import com.jurisgames.raices.ui.ReminderPrefs
import com.jurisgames.raices.ui.mealsToday
import com.jurisgames.raices.ui.tr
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
            // Raices: today's planned meals, by name, from every kitchen (nothing planned: no reminder)
            val names = node.lists().flatMap { l ->
                runCatching {
                    val recipes = node.recipes(l.id).associate { it.id to it.name }
                    node.plan(l.id, today, today).map { m -> if (m.recipeId.isNotEmpty()) recipes[m.recipeId].orEmpty() else m.text }
                }.getOrDefault(emptyList())
            }
            val text = mealsToday(names) ?: return@runCatching
            posted.edit().putString("daily", today).apply()
            post(ctx, text)
        }
        schedule(ctx)
    }

    private fun post(ctx: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Reminders"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // on the lock screen only "Raices reminder": nothing about the home shows before the phone is unlocked
        val public = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(tr("Raices reminder")).build()
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Raices")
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
