package com.example.f1countdown

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

data class Session(val name: String, val start: Long, val end: Long)
data class Race(val name: String, val url: String, val sessions: List<Session>,
    val round: Int = 0, val nextName: String? = null)

object Schedule {
    private fun parse(json: String): List<Race> {
        val races = JSONArray(json)
        return (0 until races.length()).map { i ->
            val r = races.getJSONObject(i)
            val list = r.getJSONArray("sessions")
            Race(r.getString("name"), r.getString("url"), (0 until list.length()).map {
                val s = list.getJSONObject(it)
                Session(s.getString("name"), Instant.parse(s.getString("start")).toEpochMilli(),
                    Instant.parse(s.getString("end")).toEpochMilli())
            })
        }
    }

    private fun download(): String? = runCatching {
        val c = URL(BuildConfig.SCHEDULE_URL).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.inputStream.bufferedReader().use { it.readText() }.also { require(parse(it).isNotEmpty()) }
    }.getOrNull()

    fun next(context: Context, force: Boolean): Race? {
        val prefs = context.getSharedPreferences("f1", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // Once a day is plenty. After a failure, wait an hour before trying again.
        val stale = now - prefs.getLong("fetched", 0) > 24 * 3_600_000L
        val mayRetry = now - prefs.getLong("tried", 0) > 3_600_000L
        if (force || (stale && mayRetry)) {
            prefs.edit().putLong("tried", now).apply()
            download()?.let { prefs.edit().putString("json", it).putLong("fetched", now).apply() }
        }
        fun upcoming(json: String?) = runCatching {
            val all = parse(json!!)
            val i = all.indexOfFirst { it.sessions.last().end > now }
            val race = all[i]
            val season = race.url.substringBeforeLast('/')
            race.copy(round = all.take(i + 1).count { it.url.substringBeforeLast('/') == season },
                nextName = all.getOrNull(i + 1)?.name)
        }.getOrNull()
        // Downloaded copy first, then the copy built into the APK
        return upcoming(prefs.getString("json", null)) ?: upcoming(runCatching {
            context.assets.open("schedule.json").bufferedReader().use { it.readText() }
        }.getOrNull())
    }
}
