package com.crescendotime.attendancetime

import java.util.concurrent.atomic.AtomicLong
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.provider.Settings
import android.util.AtomicFile
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import com.crescendotime.attendancetime.update.Updater
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Saves small files locked with a key that never leaves the phone's secure hardware. */
class Vault(private val dir: File, private val key: () -> SecretKey = ::hardwareKey) {
    fun write(name: String, text: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val f = AtomicFile(File(dir, name))
        val o = f.startWrite()
        try { o.write(c.iv.size); o.write(c.iv); o.write(c.doFinal(text.toByteArray())); f.finishWrite(o) } catch (e: Exception) { f.failWrite(o); throw e }
    }

    fun read(name: String): String? = runCatching {
        val b = AtomicFile(File(dir, name)).readFully()
        val n = b[0].toInt()
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 1, n)) }.doFinal(b, 1 + n, b.size - 1 - n).decodeToString()
    }.getOrNull()

    fun delete(name: String) = AtomicFile(File(dir, name)).delete()

    companion object {
        private fun hardwareKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey("vault", null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder("vault", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
        }
    }
}

private fun Person.json() = JSONObject().put("id", id).put("name", name).put("birthday", birthday).put("gender", gender).put("status", status).put("hasPhoto", hasPhoto).put("num", num).put("was", JSONArray(was)).put("faces", JSONArray().also { f -> faces.forEach { f.put(it.json()) } })

data class AppState(
    val loaded: Boolean = false,
    val link: Link? = null,
    val online: Boolean = false,
    val notice: String? = null,
    val people: List<Person> = emptyList(),
    val initial: Boolean = true,
    val counting: Int = 0,
    val sessions: List<Session> = emptyList(),
    /** The session being counted or looked at, with everything the server and this phone know about it. */
    val session: Session? = null,
    val marks: Map<String, Mark> = emptyMap(),
    val waiting: Int = 0,
    /** Rooms, date and time, as the server last set them. */
    val plan: Plan = Plan(),
    /** The server was tried and did not answer. */
    val lost: Boolean = false,
    /** Faces on the PC that someone still has to look at. */
    val reviews: Int = 0
) {
    /** Counts, or whole sessions, the PC has not heard of yet. */
    val unsent: Boolean get() = waiting > 0 || sessions.any { it.local }

    private val shared by lazy { people.groupingBy { it.name.lowercase() }.eachCount().filterValues { it > 1 }.keys }
    /** The number to show beside a name: only when someone else has that name too. */
    fun tag(p: Person): String = if (p.name.lowercase() in shared) p.pid else ""
    /** The name in a sentence or a small label, with the number when it is needed. */
    fun called(p: Person): String = tag(p).let { if (it.isEmpty()) p.name else "${p.name} ($it)" }
}

class SameName(val others: List<Person>) : Exception()

private const val DAY = 24 * 60 * 60_000L

class Repo(private val context: Context, private val vault: Vault = Vault(context.filesDir), private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val uptime: () -> Long = SystemClock::elapsedRealtime) {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state
    private val _update = MutableStateFlow<String?>(null)
    /** The newer version to warn about, or null. */
    val update: StateFlow<String?> = _update
    private var watching: Job? = null
    private var askAt = 0L
    private var uploading = false
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var epoch = ""
    private var rev = 0L
    private var code = "" // this phone's own, from the PC, for the names of strangers
    private var unknowns = 0 // the highest number the PC has had with that code, named since or not
    private var clock = 0L // server time minus phone time
    // Server time as last heard, and how long the phone had then been on. Counting on from these
    // stays right when someone changes the phone's time while it is away from the server.
    private class Heard(val server: Long, val up: Long)
    @Volatile private var heard: Heard? = null
    private val boot get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    @Volatile private var live = false // this phone's camera is counting
    private var loop: Job? = null
    private var sender: Job? = null
    @Volatile private var line: OpenLine? = null
    private val due = Channel<Unit>(Channel.CONFLATED) // something may be waiting to be sent or asked
    private val back = Channel<Unit>(Channel.CONFLATED) // the network changed, so try again at once
    private var network: ConnectivityManager.NetworkCallback? = null
    private val sending = Mutex()

    /** [set] is a correction by hand; without it the camera saw them. */
    private class Waiting(val session: String, val person: String, val at: Long, val set: Boolean? = null, val room: String = "")
    private val queue = ArrayList<Waiting>() // guarded by itself
    private class Fresh(val person: Person, val session: String, val at: Long, val photo: ByteArray, val room: String)
    private val fresh = ArrayList<Fresh>() // strangers not sent yet; guarded by queue
    private class Doubt(val id: String, val face: Unclear, val session: String, val at: Long, val room: String)
    private val doubts = ArrayList<Doubt>() // faces for the review on the PC; guarded by queue
    private val starts = ArrayList<Session>() // sessions begun without the PC; guarded by queue
    private val joined = HashMap<String, String>() // id made here -> the PC's session; guarded by queue
    private val loading = Mutex()
    private val renamed = ConcurrentHashMap<String, String>() // id made here -> id the server settled on
    private val photos = LruCache<String, ByteArray>(60)

    val extra: Extra = Extra(vault, scope, { now() }, { _state.value.link?.phone ?: "" }, { renamed[it] ?: it }, ::tally, { f -> call(f) }, ::nudge)

    var sound: Boolean get() = prefs.getBoolean("sound", false); set(v) = prefs.edit().putBoolean("sound", v).apply()
    /** Android's question about notifications comes up once, the first time counts are left waiting. */
    var askedNotice: Boolean get() = prefs.getBoolean("notice", false); set(v) = prefs.edit().putBoolean("notice", v).apply()
    var room: String get() = prefs.getString("room", "Main room")!!; set(v) = prefs.edit().putString("room", v).apply()
    /** The chosen room as the server has it now: the first one when the choice is gone. */
    fun chosen(plan: Plan = _state.value.plan): Room = plan.rooms.firstOrNull { it.name.equals(room, true) } ?: plan.rooms.firstOrNull() ?: Room(room, "")
    /** The room this camera is counting in. A change on the server does not move a count already running. */
    var countingRoom = ""
        private set

    private val log = File(context.filesDir, "debug.txt")
    var debug: Boolean get() = prefs.getBoolean("debug", false); set(v) { prefs.edit().putBoolean("debug", v).apply(); Debug.set(log, v); Debug.log { "Debug logging on, version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}, Android ${android.os.Build.VERSION.RELEASE}" } }
    fun debugText(): ByteArray = runCatching { log.readBytes() }.getOrDefault(ByteArray(0))
    init { Debug.set(log, debug) }

    @androidx.annotation.VisibleForTesting internal fun fill(s: AppState, pics: Map<String, ByteArray>) { _state.value = s; pics.forEach { (k, v) -> photos.put(k, v) } }

    fun now() = heard?.let { it.server + (uptime() - it.up) } ?: (System.currentTimeMillis() + clock)

    /** Whether nothing seen at [at] counts in this session any more. The server judges the same by the time on each count. */
    fun over(x: Session, at: Long = now()): Boolean {
        val (day, minute) = dayAndMinute(at)
        return x.closed || day.toString() != x.date || !x.reopened && minute >= x.end
    }

    /** Sets this phone's idea of the time by the server's. True when it has to be saved again. */
    private fun setTime(server: Long, offset: Int?): Boolean {
        val diff = server - System.currentTimeMillis()
        val moved = heard == null || abs(diff - clock) > 2000 || offset != serverOffset
        heard = Heard(server, uptime()); clock = diff; serverOffset = offset
        return moved
    }

    private fun saveTime() {
        val h = heard ?: return
        vault.write("time", JSONObject().put("clock", clock).put("server", h.server).put("up", h.up).put("boot", boot).apply { serverOffset?.let { put("offset", it) } }.toString())
    }

    private fun readTime() {
        val j = vault.read("time")?.let { JSONObject(it) } ?: return
        clock = j.getLong("clock"); serverOffset = if (j.has("offset")) j.getInt("offset") else null
        // The time since the phone was switched on only carries over within that same run.
        heard = if (boot > 0 && j.getInt("boot") == boot && j.getLong("up") <= uptime()) Heard(j.getLong("server"), j.getLong("up")) else null
    }

    suspend fun load() = withContext(Dispatchers.IO) { loading.withLock { if (!_state.value.loaded) read() } }

    private fun read() {
        val link = vault.read("link")?.let { JSONObject(it) }?.run { Link(getString("host"), getInt("port"), getString("print"), getString("token"), getString("phone"), getString("server")) }
        serverOffset = null; heard = null
        if (link != null) {
            vault.read("plan")?.let { t -> JSONObject(t).plan()?.let { p -> _state.update { it.copy(plan = p) } } }
            vault.read("people")?.let { t ->
                val j = JSONObject(t)
                epoch = j.getString("epoch"); rev = j.getLong("rev"); clock = j.optLong("clock"); unknowns = j.optInt("unknowns"); code = j.optString("code")
                _state.update { it.copy(people = j.getJSONArray("people").map { person() }, initial = j.optBoolean("initial")) }
            }
            readTime()
            vault.read("fresh")?.let { t ->
                synchronized(queue) { JSONArray(t).map { Fresh(getJSONObject("p").person(), getString("s"), getLong("at"), Base64.decode(getString("photo"), Base64.NO_WRAP), optString("r")) }.let { fresh += it } }
                numberFresh()
            }
            extra.load()
            vault.read("queue")?.let { t -> synchronized(queue) { JSONArray(t).map { Waiting(getString("s"), getString("p"), getLong("at"), if (has("set")) getBoolean("set") else null, optString("r")) }.let { queue += it } } }
            vault.read("doubts")?.let { t -> synchronized(queue) { JSONArray(t).map { Doubt(getString("id"), Unclear(getJSONArray("faces").let { a -> List(a.length()) { a.getJSONArray(it).floats() } }, Base64.decode(getString("photo"), Base64.NO_WRAP), getString("gender")), getString("s"), getLong("at"), optString("r")) }.let { doubts += it } } }
            vault.read("starts")?.let { t -> synchronized(queue) { JSONArray(t).map { session() }.let { starts += it } } }
        }
        _state.update { it.copy(link = link, loaded = true, people = withFresh(it.people)) }
        tally()
    }

    /** Brings the numbers on screen, and the job that sends while the app is closed, in line with what is waiting. */
    private fun tally() {
        val (n, own) = synchronized(queue) {
            queue.size + fresh.size + doubts.size to starts.map { s -> s.copy(count = (queue.filter { it.session == s.id && it.set != false }.map { it.person } + fresh.filter { it.session == s.id }.map { it.person.id }).distinct().size) }
        }
        _state.update { s -> s.copy(waiting = n, sessions = own.asReversed() + s.sessions.filter { !it.local }) }
        runCatching { SendJob.plan(context, n > 0 || own.isNotEmpty() || extra.pending) }
    }

    private fun saveDoubts() {
        synchronized(queue) { vault.write("doubts", JSONArray().also { a -> doubts.forEach { d -> a.put(JSONObject().put("id", d.id).put("s", d.session).put("at", d.at).put("r", d.room).put("gender", d.face.gender).put("photo", Base64.encodeToString(d.face.photo, Base64.NO_WRAP)).put("faces", d.face.faces.json())) } }.toString()) }
        tally()
    }

    private fun saveStarts() {
        synchronized(queue) { vault.write("starts", JSONArray().also { a -> starts.forEach { a.put(JSONObject().put("id", it.id).put("date", it.date).put("start", it.start).put("end", it.end).put("room", it.room)) } }.toString()) }
        tally()
    }

    private fun List<FloatArray>.json() = JSONArray().also { a -> forEach { a.put(it.json()) } }

    /** What this phone has counted in a session and not sent yet. */
    private fun mine(session: String): Map<String, Mark> = synchronized(queue) {
        (queue.filter { it.session == session && it.set == null }.map { it.person to it.at } + fresh.filter { it.session == session }.map { it.person.id to it.at }).associate { (id, at) -> id to Mark(id, true, at, "", false) }
    }

    private fun corrections(session: String): Map<String, Mark> = synchronized(queue) { queue.filter { it.session == session && it.set != null }.associate { it.person to Mark(it.person, it.set!!, it.at, _state.value.link?.phone ?: "", true) } }

    private fun saveLink(l: Link) = vault.write("link", JSONObject().put("host", l.host).put("port", l.port).put("print", l.print).put("token", l.token).put("phone", l.phone).put("server", l.server).toString())

    private fun savePeople() {
        val s = _state.value
        vault.write("people", JSONObject().put("epoch", epoch).put("rev", rev).put("clock", clock).put("unknowns", unknowns).put("code", code).put("initial", s.initial).put("people", JSONArray().also { a ->
            val local = synchronized(queue) { fresh.map { it.person.id } }
            s.people.forEach { p -> if (p.id !in local) a.put(p.json()) }
        }).toString())
    }

    /** Without a code yet, the name is a plain Unknown-N; the PC puts the code in when it arrives. */
    private fun nextUnknown(known: List<Person>): String {
        val prefix = if (code.isEmpty()) "Unknown-" else "Unknown-$code-"
        val top = known.maxOfOrNull { if (it.name.startsWith(prefix)) it.name.removePrefix(prefix).toIntOrNull() ?: 0 else 0 } ?: 0
        return prefix + (maxOf(top, if (code.isEmpty()) 0 else unknowns) + 1).toString().padStart(if (code.isEmpty()) 1 else 2, '0')
    }

    /** Strangers saved by an older version have no number yet. */
    private fun numberFresh() = synchronized(queue) {
        fresh.indices.forEach { i ->
            val f = fresh[i]
            if (f.person.name == "Unknown") fresh[i] = Fresh(f.person.copy(name = nextUnknown(_state.value.people + fresh.map { it.person })), f.session, f.at, f.photo, f.room)
        }
    }

    private fun withFresh(l: List<Person>): List<Person> {
        val add = synchronized(queue) { fresh.map { it.person } }
        return if (add.isEmpty()) l else (l.filter { p -> add.none { it.id == p.id } } + add).sortedBy { it.name.lowercase() }
    }

    private fun saveFresh() {
        synchronized(queue) { vault.write("fresh", JSONArray().also { a -> fresh.forEach { a.put(JSONObject().put("p", it.person.json()).put("s", it.session).put("at", it.at).put("r", it.room).put("photo", Base64.encodeToString(it.photo, Base64.NO_WRAP))) } }.toString()) }
        tally()
    }

    private fun saveQueue() {
        synchronized(queue) { vault.write("queue", JSONArray().also { a -> queue.forEach { a.put(JSONObject().put("s", it.session).put("p", it.person).put("at", it.at).put("r", it.room).apply { if (it.set != null) put("set", it.set) }) } }.toString()) }
        tally()
    }

    private fun api(l: Link) = Api(l.host, l.port, l.print, l.token)

    private suspend fun <T> call(f: (Api) -> T): T {
        val l = _state.value.link ?: throw IOException("Pair this phone first")
        return withContext(Dispatchers.IO) {
            try { runInterruptible { f(api(l)) } } catch (e: ServerError) { Debug.log { "The PC answered ${e.code}: ${e.message}" }; if (e.code == 401) forget("This phone was unpaired on the PC. Pair it again."); throw e } catch (e: IOException) { Debug.log { "The PC was not reached: $e" }; throw IOException("Cannot reach the server. Check the Wi-Fi.", e) }
        }
    }

    suspend fun pair(p: PairCode, phone: String) {
        val l = withContext(Dispatchers.IO) { Api.pair(p, phone).also { saveLink(it) } }
        epoch = ""; rev = 0; unknowns = 0; code = ""
        _state.update { it.copy(link = l, online = true, notice = null, people = emptyList()) }
        stop(); start()
    }

    suspend fun unpair() {
        runCatching { call { it.json("/v1/unpair", JSONObject()) } }
        forget(null)
    }

    private fun forget(why: String?) {
        listOf("link", "plan", "time", "people", "queue", "fresh", "doubts", "starts").forEach { vault.delete(it) }
        synchronized(queue) { queue.clear(); fresh.clear(); doubts.clear(); starts.clear(); joined.clear() }
        extra.clear()
        renamed.clear(); photos.evictAll()
        epoch = ""; rev = 0; unknowns = 0; code = ""; live = false
        serverOffset = null; heard = null; clock = 0
        _state.value = AppState(loaded = true, notice = why)
        tally()
    }

    /** The app is on screen and keeps itself in step. */
    val open: Boolean get() = loop != null

    /** Keeps this phone in step while the app is open. */
    fun start() {
        if (loop?.isActive == true) return
        watchNetwork()
        sender = scope.launch { send() }
        loop = scope.launch { listen() }
    }

    /**
     * Holds one line open to the server, which writes on it when something changes. The phone
     * never asks on a timer: it only connects again, and hears what it missed, when the line broke.
     */
    private suspend fun listen() = coroutineScope {
        var tries = 0
        var pause = FIRST_PAUSE
        while (isActive) {
            val l = _state.value.link
            if (l == null) { delay(500); continue }
            val mine = OpenLine()
            line = mine
            try {
                hear(mine) { tries = 0; pause = FIRST_PAUSE }
                throw IOException("The server ended the line")
            } catch (e: IOException) {
                ensureActive()
                if (e is ServerError && e.code == 401) continue
                if (e is ServerError && e.code == 404) { // a server from before it could push: ask it the old way
                    try { sync(if (_state.value.online) 20 else 0); nudge(); continue } catch (old: IOException) { ensureActive() }
                }
                if (_state.value.link == null) continue
                _state.update { it.copy(online = false, lost = true) }
                // The router may have given the PC a new address.
                if (e !is ServerError && ++tries >= 2) lookAround()
                withTimeoutOrNull(pause) { back.receive() }
                pause = (pause * 2).coerceAtMost(LINE_PAUSE)
            }
        }
    }

    private fun nudge() { due.trySend(Unit) }

    /** Sends what is waiting and asks what a change calls for. It tries again only while that fails. */
    private suspend fun send() {
        var pause = FIRST_PAUSE
        for (x in due) {
            if (_state.value.link == null) continue
            try {
                flush()
                extra.flush(_state.value.session?.id?.takeIf { !it.startsWith(LOCAL) } ?: "", "$epoch $rev")
                if (extra.unsure) { delay(500); sync(0); nudge() }
                pause = FIRST_PAUSE
            } catch (e: IOException) {
                delay(pause)
                pause = (pause * 2).coerceAtMost(LONGEST_PAUSE)
                nudge()
            }
        }
    }

    /** Wi-Fi coming back or going away is heard from the phone itself, without asking anyone. */
    private fun watchNetwork() {
        if (network != null) return
        val on = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { back.trySend(Unit) }
            override fun onLost(n: Network) { line?.cut() }
        }
        runCatching { context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(on); network = on }
    }

    /** Asks GitHub for a newer version when the app opens, then once a day while it stays open. */
    fun watchUpdates() {
        if (!BuildConfig.SELF_UPDATE) return
        // A release still getting its files is asked about again each time the app is opened.
        if (watching?.isActive == true && !uploading) return
        watching?.cancel()
        watching = scope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                // A day set far ahead means the phone's clock was turned back.
                if (now >= askAt || askAt - now > DAY) {
                    val r = runInterruptible(Dispatchers.IO) { Update.ask() }
                    val have = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                    if (r != null && have != null) _update.value = Update.newer(r, have)
                    // Files are still going up: that answer does not count, so the next look asks again.
                    // Without internet, soon again.
                    uploading = r != null && have != null && Updater.later(r.tag, have) && _update.value == null
                    askAt = System.currentTimeMillis() + if (uploading) 0 else if (r == null) DAY / 24 else DAY
                }
                delay(10 * 60_000)
            }
        }
    }

    /** Asks the network for the paired PC and remembers where it is now. */
    private suspend fun lookAround() {
        val l = _state.value.link ?: return
        val (h, p) = runInterruptible(Dispatchers.IO) { Api.find(l.print.take(16)) } ?: return
        if (h == l.host && p == l.port) return
        Debug.log { "The PC moved to a new address" }
        val n = l.copy(host = h, port = p)
        saveLink(n); _state.update { s -> if (s.link?.token == l.token) s.copy(link = n) else s }
    }

    /** One try to send what is waiting, for when the app is closed. */
    suspend fun sendNow() {
        if (_state.value.link == null || synchronized(queue) { queue.isEmpty() && fresh.isEmpty() && doubts.isEmpty() && starts.isEmpty() } && !extra.pending) { tally(); return }
        try { flush(); extra.sendRoll() } catch (e: ServerError) { } catch (e: IOException) {
            try { lookAround(); flush(); extra.sendRoll() } catch (e: IOException) { }
        }
    }

    fun stop() {
        network?.let { runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        network = null
        sender?.cancel(); sender = null
        hangUp()
    }

    private fun hangUp() {
        loop?.cancel(); loop = null
        val open = line ?: return
        line = null
        scope.launch { open.cut() } // closing a secure connection is network work, not for the screen's thread
    }

    /** Opens the line again, so the server hears which session this phone is on. */
    private fun poke() { if (loop != null) { hangUp(); loop = scope.launch { listen() } } }

    /** What this phone tells the server about itself when asking for what changed. */
    private fun where(session: String) = "epoch=$epoch&since=$rev&session=$session&counting=${if (live) 1 else 0}"
    private fun onSession() = _state.value.session?.takeIf { !it.local }?.id ?: ""

    private suspend fun sync(wait: Int) {
        val s = onSession()
        val r = call { it.json("/v1/sync?${where(s)}&sessions=1&wait=$wait", readMs = (wait + 10) * 1000) }
        apply(r, s)
    }

    private suspend fun hear(open: OpenLine, heard: () -> Unit): Unit = coroutineScope {
        val s = onSession()
        // A server that says how often it speaks is given up on soon after it stops doing so,
        // such as when its PC sleeps or leaves the network.
        val last = AtomicLong(0)
        val watch = launch {
            while (true) {
                delay(5000)
                val at = last.get()
                if (at != 0L && System.nanoTime() - at > SILENT_NS) open.cut()
            }
        }
        try {
            call { it.listen("/v1/events?${where(s)}", open, QUIET_MS, { every -> if (every != null) last.set(System.nanoTime()) }) { r -> if (!open.cut) { apply(r, s); heard(); nudge() } } }
        } finally { watch.cancel() }
    }

    @Synchronized private fun apply(r: JSONObject, asked: String) {
        val full = r.getBoolean("full")
        // Two answers can cross: an older one must not undo a newer one.
        if (!full && r.getString("epoch") == epoch && r.getLong("rev") < rev) return
        val list = r.getJSONArray("people")
        val changed = full || list.length() > 0
        val was = _state.value.initial
        epoch = r.getString("epoch"); rev = r.getLong("rev")
        if (setTime(r.getLong("now"), if (r.has("zone")) r.getInt("zone") else null)) saveTime()
        unknowns = r.optInt("unknowns")
        val wasCode = code
        code = r.optString("code")
        val mine = mine(asked); val byHand = corrections(asked)
        val plan = r.plan()
        if (plan != null && plan != _state.value.plan) vault.write("plan", plan.json().toString())
        _state.update { s ->
            val people = if (!changed) s.people else {
                val m = LinkedHashMap<String, Person>()
                if (!full) s.people.forEach { m[it.id] = it }
                list.map { if (optBoolean("deleted")) m.remove(getString("id")) else m[getString("id")] = person() }
                withFresh(m.values.sortedBy { it.name.lowercase() })
            }
            val same = s.session?.id == asked && asked != ""
            s.copy(online = true, lost = false, plan = plan ?: s.plan, people = people, initial = r.getBoolean("initial"), counting = r.optInt("counting"),
                sessions = r.optJSONArray("sessions")?.map { session() }?.let { l -> s.sessions.filter { it.local } + l } ?: s.sessions, reviews = r.optInt("reviews"),
                session = if (same) r.optJSONObject("session")?.session() ?: s.session else s.session,
                marks = if (same) mine + (r.optJSONArray("marks")?.map { mark() }?.associateBy { it.person } ?: emptyMap()) + byHand else s.marks,
                link = s.link?.copy(server = r.optString("serverName", s.link.server)))
        }
        extra.apply(r, _state.value.waiting)
        if (changed || was != _state.value.initial || code != wasCode) savePeople()
    }

    private fun Session.ask() = JSONObject().put("date", date).put("start", start).put("end", end).put("room", room)

    /** Joins the session already running in this time frame, or starts it. Without the PC it starts here and joins the others later. */
    suspend fun begin(date: String, start: Int, end: Int, room: String): Boolean {
        countingRoom = room
        val want = Session(LOCAL + newId(), date, start, end, room, false, 0)
        val r = try { call { it.json("/v1/sessions/join", want.ask()) } } catch (e: IOException) {
            if (e is ServerError && e.code < 500 || _state.value.link == null) throw e
            null
        }
        if (r == null) {
            val s = _state.value
            val heardOf = listOfNotNull(s.session) + s.sessions
            val known = heardOf.firstOrNull { !over(it) && it.date == date && it.start < end && it.end > start }
            if (known == null && heardOf.any { it.closed && it.date == date && it.start == start && it.end == end }) throw IOException(ENDED)
            if (known == null) { synchronized(queue) { starts += want }; withContext(Dispatchers.IO) { saveStarts() } }
            Debug.log { "Counting starts without the PC" }
            live = true
            _state.update { it.copy(online = false, lost = true) }
            show(known ?: want)
            return known != null
        }
        val got = r.getJSONObject("session").session()
        if (got.closed) throw IOException(ENDED)
        live = true
        show(got)
        return r.getBoolean("joined")
    }

    fun show(s: Session?) {
        _state.update { it.copy(session = s, marks = if (it.session?.id == s?.id) it.marks else if (s == null) emptyMap() else mine(s.id) + corrections(s.id)) }
        poke()
    }

    fun endCounting() { live = false; poke() }

    /** Counts people this camera recognised. Works without a connection: the list is sent once the server is back. */
    fun counted(people: List<Person>) {
        val s = _state.value.session ?: return
        val t = now()
        if (over(s, t)) return
        val fresh = people.filter { it.id !in _state.value.marks }
        if (fresh.isEmpty()) return
        synchronized(queue) { fresh.forEach { queue += Waiting(joined[s.id] ?: s.id, renamed[it.id] ?: it.id, t, room = countingRoom) } }
        _state.update { st -> st.copy(marks = st.marks + fresh.map { it.id to Mark(it.id, true, t, "", false) }) }
        extra.counted(fresh.map { it.id })
        scope.launch { saveQueue(); runCatching { flush() }.onFailure { nudge() } }
    }

    /** Adds a stranger under this phone's next Unknown name and counts them. */
    fun unknown(n: Newcomer): Person? {
        val s = _state.value.session!!
        if (over(s)) return null
        val p = Person(newId(), nextUnknown(_state.value.people + synchronized(queue) { fresh.map { it.person } }), "", n.gender, if (_state.value.initial) "regular" else "new", n.faces, true)
        val t = now()
        synchronized(queue) { fresh += Fresh(p, joined[s.id] ?: s.id, t, n.photo, countingRoom) }
        _state.update { st -> st.copy(people = withFresh(st.people), marks = st.marks + (p.id to Mark(p.id, true, t, "", false))) }
        extra.counted(listOf(p.id))
        scope.launch { saveFresh(); runCatching { flush() }.onFailure { nudge() } }
        return p
    }

    /** Keeps a face nobody could settle, for someone to look at on the PC. It is not counted until then. */
    fun unclear(session: String, u: Unclear) {
        if (_state.value.link == null || _state.value.session?.let { it.id == session && over(it) } == true) return
        synchronized(queue) { doubts += Doubt(newId(), u, joined[session] ?: session, now(), countingRoom) }
        scope.launch { saveDoubts(); runCatching { flush() }.onFailure { nudge() } }
    }

    /** Turns sessions begun without the PC into the PC's own, which other phones may have counted in already. */
    private suspend fun flushStarts() {
        while (true) {
            val s = synchronized(queue) { starts.firstOrNull() } ?: return
            val real = call { it.json("/v1/sessions/join", s.ask().put("late", true)) }.getJSONObject("session").session()
            synchronized(queue) {
                joined[s.id] = real.id
                queue.replaceAll { if (it.session == s.id) Waiting(real.id, it.person, it.at, it.set, it.room) else it }
                fresh.replaceAll { if (it.session == s.id) Fresh(it.person, real.id, it.at, it.photo, it.room) else it }
                doubts.replaceAll { if (it.session == s.id) Doubt(it.id, it.face, real.id, it.at, it.room) else it }
            }
            // The counts are saved under the new id before the start is dropped, so a crash in between loses nothing.
            saveQueue(); saveFresh(); saveDoubts()
            synchronized(queue) { starts.remove(s) }
            _state.update { st -> if (st.session?.id == s.id) st.copy(session = real) else st }
            saveStarts()
            Debug.log { "A count made without the PC was joined" }
        }
    }

    private suspend fun flushDoubts() {
        while (true) {
            val d = synchronized(queue) { doubts.firstOrNull() } ?: return
            val j = JSONObject().put("id", d.id).put("session", d.session).put("at", d.at).put("room", d.room).put("gender", d.face.gender).put("photo", Base64.encodeToString(d.face.photo, Base64.NO_WRAP)).put("faces", d.face.faces.json())
            try { call { it.json("/v1/review", j) } } catch (e: ServerError) {
                if (e.code == 404) return // the PC still runs a version without the review page
                if (e.code != 400) throw e
            }
            synchronized(queue) { doubts.remove(d) }
            saveDoubts()
        }
    }

    /** The current entry behind an id this phone made up while the server was still thinking. */
    fun current(id: String): Person? { val to = renamed[id] ?: id; return _state.value.people.firstOrNull { it.id == to } }

    private suspend fun flushFresh() {
        while (true) {
            val f = synchronized(queue) { fresh.firstOrNull() } ?: return
            val j = JSONObject().put("id", f.person.id).put("name", f.person.name).put("gender", f.person.gender).put("session", f.session).put("at", f.at).put("room", f.room).put("photo", Base64.encodeToString(f.photo, Base64.NO_WRAP)).put("faces", JSONArray().also { a -> f.person.faces.forEach { a.put(it.json()) } })
            val r = try { call { it.json("/v1/unknown", j) } } catch (e: ServerError) { if (e.code != 400) throw e; null } // 400: removed on the PC meanwhile
            val p = r?.getJSONObject("person")?.person()
            synchronized(queue) {
                fresh.remove(f)
                if (p != null) { renamed[f.person.id] = p.id; queue.replaceAll { if (it.person == f.person.id) Waiting(it.session, p.id, it.at, it.set, it.room) else it } }
            }
            saveQueue()
            val m = r?.getJSONObject("result")
            _state.update { st ->
                val had = st.people.firstOrNull { it.id == p?.id && it.id != f.person.id }
                val marks = st.marks - f.person.id
                st.copy(people = (st.people.filter { it.id != f.person.id && it.id != p?.id } + listOfNotNull(had ?: p?.copy(faces = f.person.faces))).sortedBy { it.name.lowercase() },
                    marks = if (p == null || st.session?.id != f.session) marks else when (m?.getString("status")) {
                        "counted", "already" -> marks + (p.id to Mark(p.id, true, m.getLong("at"), m.getString("device"), false))
                        "removed" -> marks + (p.id to Mark(p.id, false, m.getLong("at"), m.getString("device"), true))
                        else -> marks
                    })
            }
            saveFresh()
        }
    }

    private suspend fun flush() = sending.withLock {
        flushStarts()
        flushFresh()
        flushQueue()
        flushDoubts()
    }

    private suspend fun flushQueue() {
        while (true) {
            val batch = synchronized(queue) { queue.firstOrNull()?.let { f -> queue.filter { it.session == f.session && it.set == null }.take(100).ifEmpty { listOf(f) } } } ?: return
            val s = batch[0].session
            // Corrections go after the camera's counts of the same session, so they have the last word.
            val on = batch[0].set
            if (on != null) {
                try { call { it.json("/v1/marks/set", JSONObject().put("session", s).put("person", batch[0].person).put("present", on).put("at", batch[0].at)) } } catch (e: ServerError) { if (e.code != 400) throw e } // 400: the person or session is gone
                synchronized(queue) { queue.remove(batch[0]) }
                saveQueue()
                continue
            }
            val res = try {
                call { api -> api.json("/v1/marks", JSONObject().put("session", s).put("marks", JSONArray().also { a -> batch.forEach { a.put(JSONObject().put("person", it.person).put("at", it.at).put("room", it.room)) } })) }.getJSONArray("results")
            } catch (e: ServerError) {
                if (e.code != 410) throw e
                JSONArray() // the session was deleted on the PC, so these counts have nowhere to go
            }
            synchronized(queue) { queue.removeAll(batch.toSet()) }
            saveQueue()
            val done = res.map { getString("person") to this }.toMap()
            _state.update { st ->
                if (st.session?.id != s) st else st.copy(marks = st.marks.toMutableMap().also { m ->
                    done.forEach { (id, r) ->
                        when (r.getString("status")) {
                            "counted", "already" -> m[id] = Mark(id, true, r.getLong("at"), r.getString("device"), false)
                            "removed" -> m[id] = Mark(id, false, r.getLong("at"), r.getString("device"), true)
                            else -> m.remove(id)
                        }
                    }
                })
            }
        }
    }

    /** A correction by hand. It shows at once and is sent when the PC is there. */
    fun correct(person: String, present: Boolean) {
        val s = _state.value.session ?: return
        val t = now()
        synchronized(queue) {
            val sid = joined[s.id] ?: s.id; val id = renamed[person] ?: person
            queue.removeAll { it.session == sid && it.person == id && it.set != null }
            queue += Waiting(sid, id, t, present)
        }
        _state.update { st -> st.copy(marks = st.marks + (person to Mark(person, present, t, st.link?.phone ?: "", true))) }
        scope.launch { saveQueue(); runCatching { flush() }.onFailure { nudge() } }
    }

    suspend fun register(id: String, name: String, birthday: String, gender: String, faces: List<FloatArray>, photo: ByteArray, force: Boolean): Person {
        val j = JSONObject().put("id", id).put("name", name).put("birthday", birthday).put("gender", gender).put("force", force).put("photo", Base64.encodeToString(photo, Base64.NO_WRAP)).put("faces", JSONArray().also { a -> faces.forEach { a.put(it.json()) } })
        val p = call { it.json("/v1/people", j) }.person().copy(faces = faces)
        _state.update { s -> s.copy(people = (s.people.filter { it.id != p.id } + p).sortedBy { it.name.lowercase() }) }
        return p
    }

    /** Saves the details. Throws [SameName] when that name is taken, unless [asIs]. */
    suspend fun edit(id: String, name: String, birthday: String, gender: String, asIs: Boolean) {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        // Two people can share a name: only ask when the name is being changed to one that is taken.
        if (!asIs && _state.value.people.none { it.id == id && it.name.equals(clean, true) }) {
            val others = _state.value.people.filter { it.id != id && it.name.equals(clean, true) }
            if (others.isNotEmpty()) throw SameName(others)
        }
        call { it.json("/v1/person", JSONObject().put("id", id).put("name", clean).put("birthday", birthday).put("gender", gender)) }
        _state.update { s -> s.copy(people = s.people.map { if (it.id == id) it.copy(name = clean, birthday = birthday, gender = gender) else it }.sortedBy { it.name.lowercase() }) }
    }

    suspend fun merge(keep: String, drop: String) {
        flush() // someone counted a moment ago may not be on the PC yet
        val to = renamed[keep] ?: keep; val from = renamed[drop] ?: drop
        if (to != from) call { it.json("/v1/merge", JSONObject().put("keep", to).put("drop", from)) }
        _state.update { s ->
            val m = s.marks[from]?.takeIf { it.present }
            s.copy(people = s.people.filter { it.id != from }, marks = if (m == null || s.marks[to]?.present == true) s.marks - from else s.marks - from + (to to m.copy(person = to)))
        }
        poke()
    }

    suspend fun photo(id: String): ByteArray {
        synchronized(queue) { fresh.firstOrNull { it.person.id == id } }?.let { return it.photo }
        photos[id]?.let { return it }
        return call { it.bytes("/v1/photo?id=$id") }.also { photos.put(id, it) }
    }


    companion object {
        const val LOCAL = "local-"
        private const val ENDED = "The session has ended. Open it again on the server to count more."
        fun newId() = UUID.randomUUID().toString()
        private const val FIRST_PAUSE = 1500L
        private const val LONGEST_PAUSE = 30_000L
        private const val LINE_PAUSE = 5000L // the open line is tried again this often, so the server is soon seen to be back
        private const val SILENT_NS = 25_000_000_000L // two missed lines of a server that speaks every 10 seconds
        /** The server writes at least once a minute, so this much silence means the line is dead. */
        private const val QUIET_MS = 150_000
    }
}
