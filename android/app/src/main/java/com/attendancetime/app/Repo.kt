package com.attendancetime.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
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

private fun Person.json() = JSONObject().put("id", id).put("name", name).put("birthday", birthday).put("gender", gender).put("status", status).put("hasPhoto", hasPhoto).put("faces", JSONArray().also { f -> faces.forEach { f.put(it.json()) } })

data class AppState(
    val loaded: Boolean = false,
    val link: Link? = null,
    val online: Boolean = false,
    val notice: String? = null,
    val people: List<Person> = emptyList(),
    val initial: Boolean = true,
    val phones: Int = 0,
    val counting: Int = 0,
    val sessions: List<Session> = emptyList(),
    /** The session being counted or looked at, with everything the server and this phone know about it. */
    val session: Session? = null,
    val marks: Map<String, Mark> = emptyMap(),
    val waiting: Int = 0
)

class SameName(val other: Person) : Exception()

class Repo(context: Context, private val vault: Vault = Vault(context.filesDir), private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var epoch = ""
    private var rev = 0L
    private var clock = 0L // server time minus phone time
    @Volatile private var live = false // this phone's camera is counting
    private var loop: Job? = null
    private val sending = Mutex()

    private class Waiting(val session: String, val person: String, val at: Long)
    private val queue = ArrayList<Waiting>() // guarded by itself
    private class Fresh(val person: Person, val session: String, val at: Long, val photo: ByteArray)
    private val fresh = ArrayList<Fresh>() // strangers not sent yet; guarded by queue
    private val renamed = ConcurrentHashMap<String, String>() // id made here -> id the server settled on
    private val photos = LruCache<String, ByteArray>(60)

    val extra: Extra = Extra(vault, scope, { now() }, { _state.value.link?.phone ?: "" }, { renamed[it] ?: it }, { f -> call(f) })

    var stopAtEnd: Boolean get() = prefs.getBoolean("stop", true); set(v) = prefs.edit().putBoolean("stop", v).apply()
    var sound: Boolean get() = prefs.getBoolean("sound", false); set(v) = prefs.edit().putBoolean("sound", v).apply()
    var room: String get() = prefs.getString("room", "Main room")!!; set(v) = prefs.edit().putString("room", v).apply()
    var hours: Pair<Int, Int> get() = prefs.getInt("from", 480) to prefs.getInt("till", 600); set(v) = prefs.edit().putInt("from", v.first).putInt("till", v.second).apply()

    @androidx.annotation.VisibleForTesting internal fun fill(s: AppState, pics: Map<String, ByteArray>) { _state.value = s; pics.forEach { (k, v) -> photos.put(k, v) } }

    fun now() = System.currentTimeMillis() + clock

    suspend fun load() = withContext(Dispatchers.IO) {
        val link = vault.read("link")?.let { JSONObject(it) }?.run { Link(getString("host"), getInt("port"), getString("print"), getString("token"), getString("phone"), getString("server")) }
        if (link != null) {
            vault.read("people")?.let { t ->
                val j = JSONObject(t)
                epoch = j.getString("epoch"); rev = j.getLong("rev"); clock = j.optLong("clock")
                _state.update { it.copy(people = j.getJSONArray("people").map { person() }, initial = j.optBoolean("initial")) }
            }
            vault.read("fresh")?.let { t ->
                synchronized(queue) { JSONArray(t).map { Fresh(getJSONObject("p").person(), getString("s"), getLong("at"), Base64.decode(getString("photo"), Base64.NO_WRAP)) }.let { fresh += it } }
            }
            extra.load()
            vault.read("queue")?.let { t -> synchronized(queue) { JSONArray(t).map { Waiting(getString("s"), getString("p"), getLong("at")) }.let { queue += it } } }
        }
        _state.update { it.copy(link = link, loaded = true, people = withFresh(it.people), waiting = synchronized(queue) { queue.size + fresh.size }) }
    }

    private fun saveLink(l: Link) = vault.write("link", JSONObject().put("host", l.host).put("port", l.port).put("print", l.print).put("token", l.token).put("phone", l.phone).put("server", l.server).toString())

    private fun savePeople() {
        val s = _state.value
        vault.write("people", JSONObject().put("epoch", epoch).put("rev", rev).put("clock", clock).put("initial", s.initial).put("people", JSONArray().also { a ->
            val local = synchronized(queue) { fresh.map { it.person.id } }
            s.people.forEach { p -> if (p.id !in local) a.put(p.json()) }
        }).toString())
    }

    private fun withFresh(l: List<Person>): List<Person> {
        val add = synchronized(queue) { fresh.map { it.person } }
        return if (add.isEmpty()) l else (l.filter { p -> add.none { it.id == p.id } } + add).sortedBy { it.name.lowercase() }
    }

    private fun saveFresh() = synchronized(queue) {
        vault.write("fresh", JSONArray().also { a -> fresh.forEach { a.put(JSONObject().put("p", it.person.json()).put("s", it.session).put("at", it.at).put("photo", Base64.encodeToString(it.photo, Base64.NO_WRAP))) } }.toString())
        _state.update { s -> s.copy(waiting = queue.size + fresh.size) }
    }

    private fun saveQueue() = synchronized(queue) {
        vault.write("queue", JSONArray().also { a -> queue.forEach { a.put(JSONObject().put("s", it.session).put("p", it.person).put("at", it.at)) } }.toString())
        _state.update { s -> s.copy(waiting = queue.size + fresh.size) }
    }

    private fun api(l: Link) = Api(l.host, l.port, l.print, l.token)

    private suspend fun <T> call(f: (Api) -> T): T {
        val l = _state.value.link ?: throw IOException("Pair this phone first")
        return withContext(Dispatchers.IO) {
            try { runInterruptible { f(api(l)) } } catch (e: ServerError) { if (e.code == 401) forget("This phone was unpaired on the PC. Pair it again."); throw e } catch (e: IOException) { throw IOException("Cannot reach the server. Check the Wi-Fi.", e) }
        }
    }

    suspend fun pair(p: PairCode, phone: String) {
        val l = withContext(Dispatchers.IO) { Api.pair(p, phone).also { saveLink(it) } }
        epoch = ""; rev = 0
        _state.update { it.copy(link = l, online = true, notice = null, people = emptyList()) }
        stop(); start()
    }

    suspend fun unpair() {
        runCatching { call { it.json("/v1/unpair", JSONObject()) } }
        forget(null)
    }

    private fun forget(why: String?) {
        listOf("link", "people", "queue", "fresh").forEach { vault.delete(it) }
        synchronized(queue) { queue.clear(); fresh.clear() }
        extra.clear()
        renamed.clear(); photos.evictAll()
        epoch = ""; rev = 0; live = false
        _state.value = AppState(loaded = true, notice = why)
    }

    /** Keeps this phone in step while the app is open. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var tries = 0
            while (isActive) {
                val l = _state.value.link
                if (l == null) { delay(500); continue }
                try {
                    val first = !_state.value.online
                    sync(if (first) 0 else 20)
                    tries = 0
                    flush()
                    extra.flush(_state.value.session?.id ?: "")
                } catch (e: ServerError) {
                    if (e.code == 401) continue
                    _state.update { it.copy(online = false) }; delay(3000)
                } catch (e: IOException) {
                    _state.update { it.copy(online = false) }
                    // The router may have given the PC a new address.
                    if (++tries >= 2) runInterruptible { Api.find(l.print.take(16)) }?.let { (h, p) ->
                        if (h != l.host || p != l.port) { val n = l.copy(host = h, port = p); saveLink(n); _state.update { s -> if (s.link?.token == l.token) s.copy(link = n) else s } }
                    }
                    delay(1500)
                }
            }
        }
    }

    fun stop() { loop?.cancel(); loop = null }

    /** Restarts the waiting call so a new session or screen shows at once. */
    private fun poke() { if (loop != null) { stop(); start() } }

    private suspend fun sync(wait: Int) {
        val s = _state.value.session?.id ?: ""
        val r = call { it.json("/v1/sync?epoch=$epoch&since=$rev&session=$s&counting=${if (live) 1 else 0}&sessions=1&wait=$wait", readMs = (wait + 10) * 1000) }
        apply(r, s)
    }

    private fun apply(r: JSONObject, asked: String) {
        val full = r.getBoolean("full")
        val list = r.getJSONArray("people")
        val changed = full || list.length() > 0
        val was = _state.value.initial
        epoch = r.getString("epoch"); rev = r.getLong("rev"); clock = r.getLong("now") - System.currentTimeMillis()
        val mine = synchronized(queue) { (queue.filter { it.session == asked }.map { it.person to it.at } + fresh.filter { it.session == asked }.map { it.person.id to it.at }).associate { (id, at) -> id to Mark(id, true, at, "", false) } }
        _state.update { s ->
            val people = if (!changed) s.people else {
                val m = LinkedHashMap<String, Person>()
                if (!full) s.people.forEach { m[it.id] = it }
                list.map { if (optBoolean("deleted")) m.remove(getString("id")) else m[getString("id")] = person() }
                withFresh(m.values.sortedBy { it.name.lowercase() })
            }
            val same = s.session?.id == asked && asked != ""
            s.copy(online = true, people = people, initial = r.getBoolean("initial"), phones = r.optInt("phones"), counting = r.optInt("counting"),
                sessions = r.optJSONArray("sessions")?.map { session() } ?: s.sessions,
                session = if (same) r.optJSONObject("session")?.session() ?: s.session else s.session,
                marks = if (same) mine + (r.optJSONArray("marks")?.map { mark() }?.associateBy { it.person } ?: emptyMap()) else s.marks,
                link = s.link?.copy(server = r.optString("serverName", s.link.server)))
        }
        extra.apply(r, _state.value.waiting)
        if (changed || was != _state.value.initial) savePeople()
    }

    /** Joins the session already running in this time frame, or starts it. */
    suspend fun begin(date: String, start: Int, end: Int, room: String): Boolean {
        val r = call { it.json("/v1/sessions/join", JSONObject().put("date", date).put("start", start).put("end", end).put("room", room)) }
        live = true
        show(r.getJSONObject("session").session())
        return r.getBoolean("joined")
    }

    fun show(s: Session?) {
        _state.update { it.copy(session = s, marks = if (it.session?.id == s?.id) it.marks else emptyMap()) }
        poke()
    }

    fun endCounting() { live = false; poke() }

    /** Counts people this camera recognised. Works without a connection: the list is sent once the server is back. */
    fun counted(people: List<Person>) {
        val s = _state.value.session ?: return
        val t = now()
        val fresh = people.filter { it.id !in _state.value.marks }
        if (fresh.isEmpty()) return
        synchronized(queue) { fresh.forEach { queue += Waiting(s.id, it.id, t) } }
        _state.update { st -> st.copy(marks = st.marks + fresh.map { it.id to Mark(it.id, true, t, "", false) }) }
        extra.counted(fresh.map { it.id })
        scope.launch { saveQueue(); runCatching { flush() } }
    }

    /** Adds a stranger as Unknown and counts them. The server gives the number, so phones never clash. */
    fun unknown(n: Newcomer): Person {
        val s = _state.value.session!!
        val p = Person(newId(), "Unknown", "", n.gender, if (_state.value.initial) "regular" else "new", n.faces, true)
        val t = now()
        synchronized(queue) { fresh += Fresh(p, s.id, t, n.photo) }
        _state.update { st -> st.copy(people = withFresh(st.people), marks = st.marks + (p.id to Mark(p.id, true, t, "", false))) }
        extra.counted(listOf(p.id))
        scope.launch { saveFresh(); runCatching { flush() } }
        return p
    }

    /** The current entry behind an id this phone made up while the server was still thinking. */
    fun current(id: String): Person? { val to = renamed[id] ?: id; return _state.value.people.firstOrNull { it.id == to } }

    private suspend fun flushFresh() {
        while (true) {
            val f = synchronized(queue) { fresh.firstOrNull() } ?: return
            val j = JSONObject().put("id", f.person.id).put("gender", f.person.gender).put("session", f.session).put("at", f.at).put("photo", Base64.encodeToString(f.photo, Base64.NO_WRAP)).put("faces", JSONArray().also { a -> f.person.faces.forEach { a.put(it.json()) } })
            val r = try { call { it.json("/v1/unknown", j) } } catch (e: ServerError) { if (e.code != 400) throw e; null } // 400: removed on the PC meanwhile
            synchronized(queue) { fresh.remove(f) }
            val p = r?.getJSONObject("person")?.person()
            if (p != null) renamed[f.person.id] = p.id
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
        flushFresh()
        while (true) {
            val batch = synchronized(queue) { queue.firstOrNull()?.let { f -> queue.filter { it.session == f.session }.take(100) } } ?: return@withLock
            val s = batch[0].session
            val res = try {
                call { api -> api.json("/v1/marks", JSONObject().put("session", s).put("marks", JSONArray().also { a -> batch.forEach { a.put(JSONObject().put("person", it.person).put("at", it.at)) } })) }.getJSONArray("results")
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

    suspend fun correct(person: String, present: Boolean) {
        val s = _state.value.session ?: return
        call { it.json("/v1/marks/set", JSONObject().put("session", s.id).put("person", person).put("present", present)) }
        _state.update { st -> st.copy(marks = st.marks + (person to Mark(person, present, now(), st.link?.phone ?: "", true))) }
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
        if (!asIs) _state.value.people.firstOrNull { it.id != id && it.name.equals(clean, true) }?.let { throw SameName(it) }
        call { it.json("/v1/person", JSONObject().put("id", id).put("name", clean).put("birthday", birthday).put("gender", gender)) }
        _state.update { s -> s.copy(people = s.people.map { if (it.id == id) it.copy(name = clean, birthday = birthday, gender = gender) else it }.sortedBy { it.name.lowercase() }) }
    }

    suspend fun merge(keep: String, drop: String) {
        call { it.json("/v1/merge", JSONObject().put("keep", keep).put("drop", drop)) }
        poke()
    }

    suspend fun photo(id: String): ByteArray {
        synchronized(queue) { fresh.firstOrNull { it.person.id == id } }?.let { return it.photo }
        photos[id]?.let { return it }
        return call { it.bytes("/v1/photo?id=$id") }.also { photos.put(id, it) }
    }

    suspend fun month(m: String): JSONObject = call { it.json("/v1/month?month=$m") }
    suspend fun sheet(m: String): ByteArray = call { it.bytes("/v1/export?month=$m", readMs = 40000) }

    companion object { fun newId() = UUID.randomUUID().toString() }
}
