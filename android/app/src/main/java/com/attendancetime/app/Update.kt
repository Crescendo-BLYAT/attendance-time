package com.attendancetime.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Where the warning's button goes. */
const val RELEASES = "https://github.com/Crescendo-BLYAT/attendance-time/releases/latest"

/**
 * Says when a newer release is out. This is the only thing that goes to the internet: one question
 * to GitHub for the latest release, with nothing about this phone or the list in it.
 */
object Update {
    class Release(val tag: String, val files: List<String>)

    /** null without internet, or when GitHub gives no answer. */
    fun ask(): Release? = try {
        val c = URL("https://api.github.com/repos/Crescendo-BLYAT/attendance-time/releases/latest").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "AttendanceTime")
        try {
            if (c.responseCode != 200) null else read(c.inputStream.use { it.readBytes() }.decodeToString())
        } finally { c.disconnect() }
    } catch (_: IOException) { null } catch (_: org.json.JSONException) { null }

    fun read(json: String): Release {
        val o = JSONObject(json)
        val a = o.getJSONArray("assets")
        return Release(o.getString("tag_name"), (0 until a.length()).map { a.getJSONObject(it).getString("name") })
    }

    /** The version to warn about: newer than [have] and with the phone's app already attached, else null. */
    fun newer(r: Release, have: String): String? {
        val phone = r.files.any { it.startsWith("AttendanceTime-") && it.endsWith(".apk") }
        return if (phone && later(r.tag, have)) r.tag.removePrefix("v") else null
    }

    /** Whether version [a] is after [b]. Both are x.y.z, with or without a leading v; anything after a dash is ignored. */
    fun later(a: String, b: String): Boolean {
        fun parts(s: String) = s.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() }.takeIf { p -> p.size == 3 && p.all { it != null } }?.map { it!! }
        val x = parts(a) ?: return false
        val y = parts(b) ?: return false
        return (0..2).firstOrNull { x[it] != y[it] }?.let { x[it] > y[it] } ?: false
    }
}
