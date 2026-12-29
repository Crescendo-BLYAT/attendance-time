package com.crescendotime.attendancetime

import com.crescendotime.attendancetime.update.Updater
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Says when a newer release is out, with one question to GitHub for the latest release. That and
 * the update page are all that goes to the internet, with nothing about this phone or the list in it.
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
        return if (phone && Updater.later(r.tag, have)) r.tag.removePrefix("v") else null
    }
}
