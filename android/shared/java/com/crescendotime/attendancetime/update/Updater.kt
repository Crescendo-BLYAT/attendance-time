package com.crescendotime.attendancetime.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * The update page of the phone and tablet apps: what is new, the download, and handing the file to
 * Android to install. Android only installs it over this app when it is signed with the same key.
 */
object Updater {
    /** [IDLE] offers the download, [READY] has the file and offers to install it. */
    enum class Phase { LOADING, UNREACHABLE, CURRENT, IDLE, DOWNLOADING, READY, INSTALLING }

    /** A line of the changelog: a point in the list, a small heading or plain text. */
    class Line(val kind: Char, val text: String)
    class Note(val version: String, val date: String, val lines: List<Line>)
    class State(
        val phase: Phase = Phase.LOADING, val have: String = "", val version: String = "", val size: Long = 0,
        val percent: Int = 0, val notes: List<Note> = emptyList(), val error: String? = null,
    )

    private class Asset(val name: String, val url: String, val size: Long, val sha256: String?)

    // Changed by tests.
    var latest = "https://api.github.com/repos/Crescendo-BLYAT/attendance-time/releases/latest"
    var changelog = "https://raw.githubusercontent.com/Crescendo-BLYAT/attendance-time/%s/CHANGELOG.md"

    @Volatile var state = State()
        private set
    /** Told on the main thread after every change. */
    @Volatile var changed: ((State) -> Unit)? = null
    /** The update page is what is being looked at, so Android's box may open by itself. */
    @Volatile var watching = false
    @Volatile private var front = false
    @Volatile private var allowing = false
    private var asset: Asset? = null

    private fun put(s: State) { state = s; Handler(Looper.getMainLooper()).post { changed?.invoke(state) } }
    private fun State.to(phase: Phase, percent: Int = 0, error: String? = null) = State(phase, have, version, size, percent, notes, error)

    private fun dir(c: Context) = File(c.cacheDir, "update")
    private fun have(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty()

    /** The name this app's file starts with on the release. */
    private fun prefix(c: Context) = when (c.packageName) {
        "com.crescendotime.attendancetime.server" -> "AttendanceTabletServer-"
        "com.crescendotime.attendancetime.client" -> "AttendanceTabletClient-"
        else -> "AttendanceTime-"
    }

    /** Throws away downloaded files that are installed by now. */
    fun tidy(c: Context) {
        val have = have(c)
        dir(c).listFiles()?.forEach { f ->
            val v = Regex("\\d+\\.\\d+\\.\\d+").find(f.name)?.value
            if (v == null || !later(v, have)) f.delete()
        }
    }

    /** Asks GitHub what is new. Safe to call each time the page is opened. */
    @Synchronized fun open(context: Context) {
        val c = context.applicationContext
        if (state.phase == Phase.DOWNLOADING || state.phase == Phase.INSTALLING || state.phase == Phase.LOADING && asset != null) return
        val have = have(c)
        // What is already shown stays while asking again.
        if (state.notes.isEmpty()) put(State(Phase.LOADING, have))
        thread {
            try {
                val r = JSONObject(text(latest))
                val tag = r.getString("tag_name")
                val version = tag.removePrefix("v")
                val files = r.getJSONArray("assets")
                val a = (0 until files.length()).map { files.getJSONObject(it) }
                    .firstOrNull { it.getString("name").let { n -> n.startsWith(prefix(c)) && n.endsWith(".apk") && File(n).name == n } }
                if (a == null || !later(tag, have)) { asset = null; put(State(Phase.CURRENT, have)); return@thread }
                val found = Asset(a.getString("name"), a.getString("browser_download_url"), a.getLong("size"),
                    a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
                // The changelog has every version in between. The release's own text is the fallback.
                val notes = runCatching { notes(text(changelog.format(tag)), have, tag) }.getOrNull()?.takeIf { it.isNotEmpty() }
                    ?: listOf(Note(version, r.optString("published_at").take(10), lines(r.optString("body"))))
                synchronized(this) {
                    if (state.phase == Phase.DOWNLOADING || state.phase == Phase.INSTALLING) return@thread
                    asset = found
                    val file = File(dir(c), found.name)
                    put(State(if (file.length() == found.size) Phase.READY else Phase.IDLE, have, version, found.size, 0, notes))
                }
            } catch (_: Exception) {
                if (state.notes.isEmpty()) put(State(Phase.UNREACHABLE, have))
            }
        }
    }

    /**
     * The page's button. False when Android first has to be told that this app may install
     * updates, which [allow] leads to.
     */
    @Synchronized fun press(context: Context): Boolean {
        val c = context.applicationContext
        when (state.phase) {
            Phase.IDLE -> download(c)
            Phase.READY -> return install(c)
            Phase.UNREACHABLE -> open(c)
            else -> {}
        }
        return true
    }

    /** Android's page with the switch that lets this app install updates. */
    fun allow(c: Context): Intent {
        allowing = true
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))
    }

    /** The app is in front again, such as after Android's box or settings page. */
    fun resumed(context: Context) {
        front = true
        if (allowing) {
            allowing = false
            if (state.phase == Phase.READY && context.packageManager.canRequestPackageInstalls()) install(context.applicationContext)
        } else if (state.phase == Phase.INSTALLING && asked) put(state.to(Phase.READY)) // closed without an answer
    }

    fun paused() { front = false }

    private fun download(c: Context) {
        val a = asset ?: return
        put(state.to(Phase.DOWNLOADING))
        thread {
            val part = File(dir(c).apply { mkdirs() }, a.name + ".part")
            try {
                val sum = MessageDigest.getInstance("SHA-256")
                var got = 0L
                connect(a.url).let { h ->
                    try {
                        h.inputStream.use { i ->
                            part.outputStream().use { o ->
                                val buf = ByteArray(1 shl 16)
                                while (true) {
                                    val n = i.read(buf)
                                    if (n < 0) break
                                    o.write(buf, 0, n); sum.update(buf, 0, n); got += n
                                    val p = if (a.size > 0) (got * 100 / a.size).toInt().coerceAtMost(100) else 0
                                    if (p != state.percent) put(state.to(Phase.DOWNLOADING, p))
                                }
                            }
                        }
                    } finally { h.disconnect() }
                }
                if (got != a.size || a.sha256 != null && sum.digest().joinToString("") { "%02x".format(it) } != a.sha256) throw IOException("damaged")
                if (!part.renameTo(File(part.parentFile, a.name))) throw IOException("rename")
                put(state.to(Phase.READY))
                Handler(Looper.getMainLooper()).post { if (watching && front && state.phase == Phase.READY && c.packageManager.canRequestPackageInstalls()) install(c) }
            } catch (_: Exception) {
                part.delete()
                put(state.to(Phase.IDLE, error = "The download failed. Check the internet connection and try again."))
            }
        }
    }

    /** Android's box is on the screen, or has been. */
    @Volatile private var asked = false

    @Synchronized private fun install(c: Context): Boolean {
        if (state.phase != Phase.READY) return true
        if (!c.packageManager.canRequestPackageInstalls()) return false
        val file = asset?.let { File(dir(c), it.name) }
        if (file == null || !file.isFile) { put(state.to(Phase.IDLE)); return true } // Android emptied the cache
        asked = false
        put(state.to(Phase.INSTALLING))
        thread {
            try {
                val installer = c.packageManager.packageInstaller
                installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(c.packageName); setSize(file.length()) }
                val id = installer.createSession(params)
                installer.openSession(id).use { s ->
                    s.openWrite("app.apk", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    s.commit(PendingIntent.getBroadcast(c, id, Intent(c, InstallReceiver::class.java), flags).intentSender)
                }
            } catch (_: Exception) {
                put(state.to(Phase.READY, error = "Android could not install it. Free some space and try again."))
            }
        }
        return true
    }

    internal fun answer(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val box = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                asked = true
                runCatching { c.startActivity(box.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { put(state.to(Phase.READY, error = "Android could not open its install box.")) }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_FAILURE_ABORTED -> put(state.to(Phase.READY))
            else -> put(state.to(Phase.READY, error = "Android could not install it. " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()))
        }
    }

    private fun connect(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "AttendanceTime")
        if (c.responseCode != 200) { c.disconnect(); throw IOException("answer ${c.responseCode}") }
        return c
    }

    private fun text(url: String): String {
        val c = connect(url)
        return try { c.inputStream.use { it.readBytes() }.decodeToString() } finally { c.disconnect() }
    }

    /** The changelog's sections for versions after [have], up to [latest]. */
    fun notes(changelog: String, have: String, latest: String): List<Note> =
        Regex("(?m)^## +(\\d+\\.\\d+\\.\\d+)(?: +- +(\\S+))? *$").findAll(changelog).toList().let { heads ->
            heads.mapIndexedNotNull { i, h ->
                val v = h.groupValues[1]
                if (!later(v, have) || later(v, latest)) null
                else Note(v, h.groupValues[2], lines(changelog.substring(h.range.last + 1, heads.getOrNull(i + 1)?.range?.first ?: changelog.length)))
            }
        }

    private fun lines(markdown: String): List<Line> = markdown.lines().map { it.trim() }.filter { it.isNotEmpty() }.map {
        when {
            it.startsWith("- ") -> Line('-', it.drop(2))
            it.startsWith("#") -> Line('#', it.trimStart('#').trim())
            else -> Line(' ', it)
        }
    }

    /** Whether version [a] is after [b]. Both are x.y.z, with or without a leading v; anything after a dash is ignored. */
    fun later(a: String, b: String): Boolean {
        fun parts(s: String) = s.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() }.takeIf { p -> p.size == 3 && p.all { it != null } }?.map { it!! }
        val x = parts(a) ?: return false
        val y = parts(b) ?: return false
        return (0..2).firstOrNull { x[it] != y[it] }?.let { x[it] > y[it] } ?: false
    }
}

/** Android's answers about an install. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.answer(context, intent)
}
