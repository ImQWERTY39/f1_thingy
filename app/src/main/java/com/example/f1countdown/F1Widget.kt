package com.example.f1countdown

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

class F1Widget : AppWidgetProvider() {
    companion object { const val REFRESH = "com.example.f1countdown.REFRESH"; const val TICK = "com.example.f1countdown.TICK" }

    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        thread {
            try { render(context, intent.action == REFRESH) } finally { result.finish() }
        }
    }

    private fun render(context: Context, force: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, F1Widget::class.java))
        if (ids.isEmpty()) return
        val race = Schedule.next(context, force)
        val now = System.currentTimeMillis()
        val views = RemoteViews(mapOf(
            SizeF(110f, 110f) to build(context, race, now, false),
            SizeF(250f, 110f) to build(context, race, now, true)
        ))
        manager.updateAppWidget(ids, views)
        schedule(context, race, now)
    }

    private fun build(context: Context, race: Race?, now: Long, wide: Boolean): RemoteViews {
        val v = RemoteViews(context.packageName, if (wide) R.layout.wide else R.layout.small)
        val open = if (race == null) Intent(context, MainActivity::class.java)
            else Intent(Intent.ACTION_VIEW, Uri.parse(race.url))
        v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(context, 0, open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        fun show(id: Int, visible: Boolean) = v.setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
        show(R.id.timer, false)
        show(R.id.live, false)
        if (race == null) {
            v.setTextViewText(R.id.gp, "No schedule yet")
            v.setTextViewText(R.id.label, "Tap to retry")
            show(R.id.round, false)
            show(R.id.nextRace, false)
            return v
        }
        val s = race.sessions.first { it.end > now }
        val left = s.start - now
        val zone = ZoneId.systemDefault()
        val first = Instant.ofEpochMilli(race.sessions.first().start).atZone(zone)
        val last = Instant.ofEpochMilli(race.sessions.last().start).atZone(zone)
        val format = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        val from = if (first.month == last.month) "${first.dayOfMonth}" else first.format(format)
        show(R.id.round, true)
        v.setTextViewText(R.id.round, "Round ${race.round} · $from–${last.format(format)}")
        v.setTextViewText(R.id.gp, race.name)
        v.setTextViewText(R.id.label, if (left > 0) "${s.name} in" else s.name)
        show(R.id.nextRace, race.nextName != null)
        v.setTextViewText(R.id.nextRace, "Next: ${race.nextName}")

        if (left <= 0) {
            show(R.id.live, true)
        } else {
            show(R.id.timer, true)
            val days = left / DAY
            val values = longArrayOf(days / 7, days % 7, left % DAY / HOUR, left % HOUR / MIN)
            // Columns: 0 weeks, 1 days, 2 hours, 3 minutes, 4 live minutes:seconds
            val shown = when {
                wide -> if (days >= 7) listOf(0, 1, 2, 4) else listOf(1, 2, 4)
                days >= 7 -> listOf(0, 1, 2)
                days >= 1 -> listOf(1, 2, 3)
                else -> listOf(2, 4)
            }
            val cols = intArrayOf(R.id.col0, R.id.col1, R.id.col2, R.id.col3, R.id.clockBox)
            val nums = intArrayOf(R.id.v0, R.id.v1, R.id.v2, R.id.v3)
            val colons = intArrayOf(R.id.c1, R.id.c2, R.id.c3, R.id.c4)
            for (i in cols.indices) {
                show(cols[i], i in shown)
                if (i > 0) show(colons[i - 1], i in shown && i != shown.first())
                if (i < nums.size) v.setTextViewText(nums[i], "%02d".format(values[i]))
            }
            v.setChronometer(R.id.clock, SystemClock.elapsedRealtime() + left % HOUR, null, true)
            v.setChronometerCountDown(R.id.clock, true)
        }
        if (wide) {
            val rows = intArrayOf(R.id.s1, R.id.s2, R.id.s3, R.id.s4, R.id.s5)
            for (i in rows.indices) {
                val session = race.sessions.getOrNull(i)
                show(rows[i], session != null)
                if (session == null) continue
                val text = SpannableStringBuilder(session.name)
                val span: Any? = when {
                    session == s -> StyleSpan(Typeface.BOLD)
                    session.end <= now -> ForegroundColorSpan(0x66888888)
                    else -> null
                }
                if (span != null) text.setSpan(span, 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                v.setTextViewText(rows[i], text)
            }
        }
        return v
    }

    // Wake only when the displayed text has to change. RTC alarms don't wake a sleeping phone.
    private fun schedule(context: Context, race: Race?, now: Long) {
        val s = race?.sessions?.firstOrNull { it.end > now } ?: return
        val left = s.start - now
        val step = when {
            left >= 7 * DAY -> HOUR
            left >= DAY -> MIN // the 2x2 shows minutes here
            left >= HOUR -> HOUR
            else -> 0L
        }
        val at = when {
            left <= 0 -> s.end
            step == 0L -> s.start
            else -> s.start - (left / step) * step
        } + 50
        val tick = PendingIntent.getBroadcast(context, 1, Intent(context, F1Widget::class.java).setAction(TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (alarms.canScheduleExactAlarms()) alarms.setExact(AlarmManager.RTC, at, tick)
        else alarms.set(AlarmManager.RTC, at, tick)
    }
}
