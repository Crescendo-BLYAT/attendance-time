package com.crescendotime.attendancetime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

data class RollPerson(val person: String, val expected: Boolean, val found: Boolean, val at: Long, val device: String, val manual: Boolean)

/** A check that everyone counted today is still here. It never changes the attendance. */
data class Roll(val id: String, val started: Long, val ended: Long, val by: String, val people: Map<String, RollPerson>) {
    val expected get() = people.values.filter { it.expected }
    val missing get() = people.values.filter { it.expected && !it.found }
    /** When the last expected person was found. */
    val done get() = expected.filter { it.found }.maxOfOrNull { it.at }?.coerceAtLeast(started) ?: started
}

class Away(val last: LocalDate, val missed: Int)
class Birthday(val person: String, val date: LocalDate)

/** What the PC noticed about people from the days already counted. */
class Moments(val expected: Set<String> = emptySet(), val streak: Map<String, Int> = emptyMap(), val away: Map<String, Away> = emptyMap(), val birthdays: List<Birthday> = emptyList())

data class ExtraState(
    val roll: Roll? = null,
    /** Everyone counted today, on any phone, as far as this phone knows. */
    val here: Set<String> = emptySet(),
    val noticing: Boolean = true,
    val moments: Moments = Moments()
)

/** Something nice to say when the camera counts someone. */
class Cheer(val glyph: Glyph, val title: String, val sub: String)

fun JSONObject.rollPerson() = RollPerson(getString("person"), optBoolean("expected"), optBoolean("found"), optLong("at"), optString("device"), optBoolean("manual"))
fun JSONObject.roll() = Roll(getString("id"), getLong("started"), optLong("ended"), optString("by"), getJSONArray("people").map { rollPerson() }.associateBy { it.person })
private fun RollPerson.json() = JSONObject().put("person", person).put("expected", expected).put("found", found).put("at", at).put("device", device).put("manual", manual)
private fun Roll.json() = JSONObject().put("id", id).put("started", started).put("ended", ended).put("by", by).put("people", JSONArray().also { a -> people.values.forEach { a.put(it.json()) } })
private fun JSONArray.strings() = List(length()) { getString(it) }

/** 29 February is kept on the 28th in short years. */
fun isBirthday(born: String, day: LocalDate): Boolean = runCatching { LocalDate.parse(born).withYear(day.year) == day }.getOrDefault(false)

/** Milestones worth a word: 10, 25, 50, 100 and every hundred after that. */
fun milestone(days: Int) = days == 10 || days == 25 || days == 50 || days > 0 && days % 100 == 0

fun cheer(p: Person, day: LocalDate, s: ExtraState): Cheer? {
    if (!s.noticing || p.unknown) return null
    val first = p.name.substringBefore(' ')
    val run = (s.moments.streak[p.id] ?: 0) + 1
    val away = s.moments.away[p.id]
    return when {
        isBirthday(p.birthday, day) -> Cheer(Glyph.Cake, "It's $first's birthday", "Wish them a happy birthday")
        away != null -> Cheer(Glyph.Heart, "Welcome back, $first", "Last here on ${away.last.long()}")
        milestone(run) -> Cheer(Glyph.Heart, "$run in a row for $first", "Has not missed a usual day since")
        else -> null
    }
}

/**
 * Roll calls and moments. Everything a roll call needs is on the phone, so it can start and
 * finish out of reach of the PC; what was found is sent as soon as the PC answers again.
 */
class Extra(private val vault: Vault, private val scope: CoroutineScope, private val now: () -> Long, private val me: () -> String, private val real: (String) -> String, private val saved: () -> Unit, private val call: suspend ((Api) -> JSONObject) -> JSONObject,
    private val failed: () -> Unit = {}) {
    private val _state = MutableStateFlow(ExtraState())
    val state: StateFlow<ExtraState> = _state

    private val lock = Any()
    private var hereDay = ""
    private val mine = HashSet<String>() // counted here and not yet known to be on the PC
    private val todo = LinkedHashMap<String, RollPerson>() // found or taken off here, not sent yet
    private var known = true // the PC has this roll call
    private var ending = 0L
    private var ask = false // the PC says it is over: fetch how it ended
    private var silent = 0
    private var asked = "" // what the moments were last asked for
    private var askedAt = 0L
    private val sending = Mutex()

    @androidx.annotation.VisibleForTesting internal fun fill(s: ExtraState) { _state.value = s; hereDay = day(); asked = "x"; askedAt = Long.MAX_VALUE / 2 }

    private fun day() = dayAndMinute(now()).first.toString()

    fun load() = synchronized(lock) {
        val j = vault.read("extra")?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@synchronized
        hereDay = j.optString("day"); known = j.optBoolean("known", true); ending = j.optLong("ending"); ask = j.optBoolean("ask")
        mine += j.getJSONArray("mine").strings()
        j.getJSONArray("todo").map { rollPerson() }.forEach { todo[it.person] = it }
        _state.value = ExtraState(j.optJSONObject("roll")?.roll(), j.getJSONArray("here").strings().toSet(), j.optBoolean("noticing", true))
    }

    private fun save() {
        synchronized(lock) {
        val s = _state.value
        vault.write("extra", JSONObject().put("day", hereDay).put("known", known).put("ending", ending).put("ask", ask).put("noticing", s.noticing).put("mine", JSONArray(mine.toList())).put("here", JSONArray(s.here.toList()))
            .put("todo", JSONArray().also { a -> todo.values.forEach { a.put(it.json()) } }).also { if (s.roll != null) it.put("roll", s.roll.json()) }.toString())
        }
        saved()
    }

    /** Something about a roll call still has to reach the PC. */
    val pending: Boolean get() = synchronized(lock) { _state.value.roll != null && (!known || todo.isNotEmpty() || ending != 0L || ask) }

    fun clear() = synchronized(lock) {
        vault.delete("extra"); mine.clear(); todo.clear(); hereDay = ""; known = true; ending = 0; ask = false; silent = 0; asked = ""
        _state.value = ExtraState()
    }

    /** This phone's camera counted them just now. */
    fun counted(ids: List<String>) {
        synchronized(lock) {
            if (hereDay != day()) { hereDay = day(); mine.clear(); _state.update { it.copy(here = emptySet()) } }
            mine += ids
            _state.update { it.copy(here = it.here + ids) }
        }
        scope.launch { save() }
    }

    /** The server has said once that there is no roll call here: it has to be asked again to be sure. */
    val unsure: Boolean get() = synchronized(lock) { silent > 0 }

    /** Takes in what came from the server. [waiting] is how many counts the PC has not heard yet. */
    fun apply(r: JSONObject, waiting: Int) {
        if (!r.has("here")) return // an older server
        val changed = synchronized(lock) {
            val was = _state.value
            if (hereDay != day()) { hereDay = day(); mine.clear() }
            if (waiting == 0) mine.clear()
            val here = r.getJSONArray("here").strings().toSet() + mine.map(real)
            val on = r.optBoolean("noticing", true)
            val theirs = r.optJSONObject("roll")?.roll()
            val ours = was.roll
            val roll = when {
                ours != null && !known -> ours // the PC has not heard of it yet
                theirs != null -> { silent = 0; if (theirs.id != ours?.id && ending == 0L) todo.clear(); overlay(theirs) }
                // An answer already under way can still be from before it started, so one is not enough.
                ours != null && ours.ended == 0L && ++silent >= 2 -> { silent = 0; ask = true; ours.copy(ended = now()) }
                else -> ours
            }
            _state.value = was.copy(roll = roll, here = here, noticing = on, moments = if (on) was.moments else Moments())
            if (on && !was.noticing) asked = ""
            was.here != here || was.roll != roll || was.noticing != on
        }
        if (changed) save()
    }

    /** What the PC says, with what it has not heard from this phone on top. */
    private fun overlay(r: Roll): Roll {
        val m = LinkedHashMap(r.people)
        todo.values.forEach { t -> m[t.person] = t.copy(expected = m[t.person]?.expected ?: false) }
        return r.copy(people = m, ended = if (r.ended == 0L) ending else r.ended)
    }

    /** Starts a roll call, or joins the one going on. */
    fun startRoll() {
        synchronized(lock) {
            val s = _state.value
            if (s.roll != null && s.roll.ended == 0L) return
            val who = if (hereDay == day()) s.here else emptySet()
            if (who.isEmpty()) return
            todo.clear(); known = false; ending = 0; ask = false; silent = 0
            _state.value = s.copy(roll = Roll(Repo.newId(), now(), 0, me(), who.map(real).associateWith { RollPerson(it, true, false, 0, "", false) }))
        }
        push()
    }

    /** Returns how many of them were still missing. The camera leaves alone anyone set by hand. */
    fun found(ids: List<String>): Int {
        val new = synchronized(lock) {
            val r = _state.value.roll ?: return 0
            if (r.ended != 0L) return 0
            ids.distinct().filter { r.people[it]?.let { p -> !p.found && !p.manual } ?: true }.also { l -> set(r, l, true, false) }
        }
        if (new.isNotEmpty()) push()
        return new.size
    }

    fun byHand(id: String, found: Boolean) {
        synchronized(lock) { set(_state.value.roll ?: return, listOf(id), found, true) }
        push()
    }

    private fun set(r: Roll, ids: List<String>, found: Boolean, manual: Boolean) {
        if (ids.isEmpty()) return
        val m = LinkedHashMap(r.people)
        for (id in ids) {
            // Never older than what is there, or the PC would take it for old news.
            val p = RollPerson(id, m[id]?.expected ?: false, found, maxOf(now(), (m[id]?.at ?: 0) + 1), me(), manual)
            m[id] = p; todo[id] = p
        }
        _state.update { it.copy(roll = r.copy(people = m)) }
    }

    fun endRoll() {
        synchronized(lock) {
            val r = _state.value.roll ?: return
            if (r.ended != 0L) return
            ending = now()
            _state.update { it.copy(roll = r.copy(ended = ending)) }
        }
        push()
    }

    private fun push() { scope.launch { save(); try { sendRoll() } catch (_: IOException) { failed() } } }

    /** Called whenever the PC answers. [stamp] changes with anything on the PC, and Moments are asked for again. */
    suspend fun flush(session: String, stamp: String) {
        sendRoll()
        val want = "$session ${day()} $stamp"
        if (_state.value.noticing && (want != asked || now() - askedAt > 600_000)) try {
            val j = call { it.json("/v1/notice?session=$session") }
            asked = want; askedAt = now()
            _state.update {
                it.copy(moments = Moments(j.getJSONArray("expected").strings().toSet(), j.getJSONArray("streak").map { getString("id") to getInt("days") }.toMap(),
                    j.getJSONArray("away").map { getString("id") to Away(LocalDate.parse(getString("last")), getInt("missed")) }.toMap(),
                    j.getJSONArray("birthdays").map { Birthday(getString("id"), LocalDate.parse(getString("date"))) }))
            }
        } catch (e: ServerError) { asked = want; askedAt = now() } // an older server
    }

    suspend fun sendRoll() = sending.withLock {
        while (true) {
            val sent: List<RollPerson>
            val end: Long
            val fresh: Boolean
            val body = synchronized(lock) {
                val r = _state.value.roll ?: return@withLock
                if (!pending) return@withLock
                sent = todo.values.toList(); end = if (ending != 0L) ending else if (ask) r.ended else 0L; fresh = !known
                JSONObject().put("id", r.id).put("started", r.started).put("ended", end).put("seen", JSONArray().also { a -> sent.forEach { a.put(it.json().put("person", real(it.person))) } })
                    .put("expected", JSONArray().also { a -> if (fresh) r.expected.forEach { a.put(real(it.person)) } })
            }
            val r = try { call { it.json("/v1/roll", body) }.roll() } catch (e: ServerError) { if (e.code != 400 && e.code != 404) throw e; null }
            synchronized(lock) {
                val cur = _state.value.roll
                // Not taken: an older server, or the data on the PC was erased. The list on this phone stays as it is.
                sent.forEach { if (todo[it.person] == it) todo.remove(it.person) }
                if (cur?.id != body.getString("id")) return@synchronized
                known = true; ask = false; silent = 0
                if (ending == end) ending = 0
                if (r != null) _state.update { it.copy(roll = overlay(r)) }
            }
            save()
        }
    }
}
