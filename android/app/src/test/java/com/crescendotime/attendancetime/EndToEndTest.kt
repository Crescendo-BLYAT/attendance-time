package com.crescendotime.attendancetime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.util.Base64
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.spec.SecretKeySpec

fun Bitmap.frame(): Frame {
    val px = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    val b = ByteArray(px.size * 4)
    px.forEachIndexed { i, p -> b[i * 4] = Color.red(p).toByte(); b[i * 4 + 1] = Color.green(p).toByte(); b[i * 4 + 2] = Color.blue(p).toByte() }
    return Frame(width, height, width * 4, b)
}

/**
 * Two phones, the real server and real face photos. Needs ATT_SERVER (the server built for this
 * computer) and ATT_FACES (files named person_shot.jpg); skipped without them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EndToEndTest {
    private val dir = File(System.getenv("ATT_FACES") ?: "/none")
    private val faces = Faces { File("src/main/assets/$it").readBytes() }
    private val data = File.createTempFile("att", "").apply { delete(); mkdirs() }
    private lateinit var server: Process
    private lateinit var admin: String

    private fun launch() {
        server = ProcessBuilder(System.getenv("ATT_SERVER"), "-headless", "-data", data.path, "-port", "18787").redirectErrorStream(true).start()
        admin = server.inputStream.bufferedReader().lineSequence().first { it.startsWith("http") }
    }

    private fun pc(path: String, body: JSONObject? = null): String {
        val c = URL(admin.substringBefore("/#") + path).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        c.setRequestProperty("X-Token", admin.substringAfter('#'))
        if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
        return c.inputStream.use { it.readBytes() }.decodeToString()
    }

    @Before fun up() { assumeTrue(dir.isDirectory && System.getenv("ATT_SERVER") != null); launch() }
    @After fun down() { if (::server.isInitialized) server.destroy(); data.deleteRecursively() }

    /** Photos of each person that show one face looking at the camera; the app waits for that before adding anyone. */
    private val shots by lazy {
        (0..13).map { p -> (0..4).map { File(dir, "%02d_%d.jpg".format(p, it)) }.filter { it.exists() }.filter { f -> faces.find(BitmapFactory.decodeFile(f.path).frame()).let { it.size == 1 && kotlin.math.abs(it[0].turn) < 0.22f } } }.filter { it.size >= 2 }
    }

    /** A camera picture with up to six people in it. */
    private fun room(people: List<Int>, shot: Int, shift: Int = 0): Frame {
        val b = Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888)
        val c = Canvas(b).apply { drawColor(Color.rgb(120, 130, 140)) }
        people.forEachIndexed { i, p ->
            val x = 40 + (i % 3) * 300 + shift; val y = 100 + (i / 3) * 420
            c.drawBitmap(BitmapFactory.decodeFile(shots[p][shot].path), null, Rect(x, y, x + 280, y + 280), null)
        }
        return b.frame()
    }

    private fun phone(name: String): Repo {
        val ctx: Context = RuntimeEnvironment.getApplication()
        return Repo(ctx, Vault(File(ctx.filesDir, name).apply { mkdirs() }) { SecretKeySpec(ByteArray(32) { 7 }, "AES") })
    }

    private fun pairCode(): PairCode {
        val j = JSONObject(pc("/a/pair", JSONObject()))
        val png = Base64.decode(j.getString("qr").substringAfter(','), Base64.DEFAULT)
        val text = readQr(BitmapFactory.decodeByteArray(png, 0, png.size).copy(Bitmap.Config.ARGB_8888, false).frame())
        return PairCode.read(text!!)!!.copy(hosts = listOf("127.0.0.1"))
    }

    private suspend fun until(what: String, ok: () -> Boolean) = try { withTimeout(25000) { while (!ok()) delay(50) } } catch (e: Exception) { throw AssertionError("waited too long: $what") }

    /** Points a phone at the room for a few pictures, the way the counting page does. */
    private fun look(repo: Repo, people: List<Int>, shot: Int, pictures: Int = 9): Tracker {
        val t = Tracker(faces)
        repeat(pictures) { n ->
            val f = room(people, shot, n * 3)
            val seen = t.update(f, faces.find(f), Matcher(repo.state.value.people), System.currentTimeMillis())
            repo.counted(seen.known)
            seen.fresh.forEach { (tr, x) -> tr.person = repo.unknown(x) }
        }
        println("looked $people/$shot: " + t.tracks.map { "${it.face.w.toInt()}px turn %.2f score %.2f ${it.person?.name}".format(it.face.turn, it.face.score) })
        return t
    }

    @Test fun wholeDay() = runBlocking {
        println("people with two clear photos: ${shots.size}")
        val a = phone("a"); val b = phone("b")
        for ((r, n) in listOf(a to "Phone 1", b to "Phone 2")) { r.load(); r.pair(pairCode(), n); r.start() }
        until("both online") { a.state.value.online && b.state.value.online }
        val (today, _) = dayAndMinute(a.now())

        // Initial scan: nobody is registered, so the first phone adds everyone by itself.
        a.begin(today.toString(), 0, 1439, "Main room")
        assertTrue("second phone joins the same session", b.begin(today.toString(), 5, 1400, "Hall"))
        val group = (0..5).toList()
        look(a, group, 0)
        until("six unknown people") { a.state.value.people.count { it.name.matches(Regex("Unknown-[A-Z]\\d-0\\d")) } == 6 && a.state.value.waiting == 0 }
        assertTrue(a.state.value.people.all { it.status == "regular" && it.hasPhoto })
        until("second phone knows them") { b.state.value.people.size == 6 && b.state.value.marks.size == 6 }

        // The second phone meets the same six in other photos: nobody is added or counted again.
        val t = look(b, group, 1)
        println("second phone recognised ${t.tracks.count { it.person != null }} of 6 from one other photo each")
        delay(1500)
        assertEquals(6, b.state.value.people.size)
        assertEquals(6, b.state.value.marks.count { it.value.present })
        assertTrue(b.state.value.marks.values.all { it.device == "Phone 1" })

        // After the initial scan a stranger lands on the New page, one entry even with two phones on them.
        pc("/a/initial/end", JSONObject())
        until("phones hear about it") { !a.state.value.initial && !b.state.value.initial }
        look(a, listOf(6), 0); look(b, listOf(6), 0)
        until("one new person") { a.state.value.waiting + b.state.value.waiting == 0 && a.state.value.people.size == 7 && b.state.value.people.size == 7 }
        val new = b.state.value.people.single { it.status == "new" }
        assertTrue("named after the phone that added them", new.name.matches(Regex("Unknown-[A-Z]\\d-0[17]")))
        val pic = b.photo(new.id)
        assertNotNull(BitmapFactory.decodeByteArray(pic, 0, pic.size))
        File("/tmp/unknown7.jpg").writeBytes(pic)

        // Naming them on one phone shows on the other.
        b.edit(new.id, "  Miguel   Aquino ", "1998-05-14", "male", false)
        until("name arrives") { a.state.value.people.any { it.name == "Miguel Aquino" } }
        val numbers = a.state.value.people.map { it.num }
        assertEquals(numbers.size, numbers.filter { it > 0 }.toSet().size)
        try { b.edit(a.state.value.people.first { it.unknown }.id, "miguel aquino", "", "", false); throw AssertionError("same name was not noticed") } catch (_: SameName) {}

        // Server goes away: counting carries on and arrives later.
        server.destroy(); server.waitFor()
        until("offline shows") { !a.state.value.online }
        val before = a.state.value.people.map { it.id }.toSet()
        look(a, listOf(7), 0)
        assertEquals(1, a.state.value.waiting)
        val away = a.state.value.people.single { it.id !in before }.name
        assertTrue("named before the server has seen them: $away", away.matches(Regex("Unknown-[A-Z]\\d-0\\d")))
        launch()
        until("sent after the server is back") { a.state.value.waiting == 0 && a.state.value.people.any { it.name == away } }
        until("other phone too") { b.state.value.people.size == 8 }

        val month = JSONObject(pc("/a/month?month=" + today.toString().take(7)))
        assertEquals(6, month.getJSONArray("regular").length()); assertEquals(2, month.getJSONArray("new").length())
        // Both phones counted in the same session, and everyone is on the page of the room that saw them first.
        val rooms = month.getJSONArray("rooms").map { getString("name") to getJSONArray("rows").length() }.toMap()
        assertEquals("$rooms", 8, rooms.getValue("Main room"))

        // Someone says the last Unknown is Miguel. Both entries become one on every phone, and the camera knows that face as Miguel from then on.
        val miguel = a.state.value.people.first { it.name == "Miguel Aquino" }.id
        a.merge(miguel, a.state.value.people.first { it.name == away }.id)
        assertEquals(7, a.state.value.people.size)
        until("joined everywhere") { b.state.value.people.size == 7 && b.state.value.people.first { it.id == miguel }.faces.size > new.faces.size && a.state.value.people.first { it.id == miguel }.faces.size > new.faces.size }
        assertEquals(7, a.state.value.marks.count { it.value.present })
        assertEquals("Miguel Aquino", look(a, listOf(7), 0).tracks.single { it.person != null }.person!!.name)
        assertEquals(7, a.state.value.people.size)

        // A phone opened again without the server still knows everyone.
        val again = phone("a"); again.load()
        assertEquals(7, again.state.value.people.size)

        // Unpaired on the PC: the phone forgets all of it.
        val id = JSONObject(pc("/a/state")).getJSONArray("devices").map { getString("id") to getString("name") }.first { it.second == "Phone 2" }.first
        pc("/a/unpair", JSONObject().put("id", id))
        until("phone forgets") { b.state.value.link == null && b.state.value.people.isEmpty() }
        a.stop(); b.stop()
    }

    private fun people() = JSONObject(pc("/a/state")).getJSONArray("people").map { getString("name") }

    /** The PC is off when both phones start. Everything arrives later and nobody is counted twice. */
    @Test fun startedWithoutThePc() = runBlocking {
        val a = phone("c"); val b = phone("d")
        for ((r, n) in listOf(a to "Phone 1", b to "Phone 2")) { r.load(); r.pair(pairCode(), n); r.start() }
        until("both online") { a.state.value.online && b.state.value.online }
        val today = dayAndMinute(a.now()).first.toString()
        server.destroy(); server.waitFor()
        until("offline shows") { !a.state.value.online && !b.state.value.online }

        assertTrue("nothing to join yet", !a.begin(today, 0, 1439, "Main room"))
        b.begin(today, 5, 1400, "Hall")
        look(a, listOf(0, 1, 2), 0); look(b, listOf(0, 1, 2), 0)
        assertEquals(3, a.state.value.marks.size); assertEquals(3, a.state.value.waiting)
        assertEquals(3, a.state.value.sessions.single { it.local }.count)
        // Someone is taken off by hand while the PC is still away.
        val off = a.state.value.people.first().id
        a.correct(off, false)
        a.stop()

        // The app is closed and opened again before the PC is back. Starting again goes on with the same count.
        delay(500)
        val again = phone("c"); again.load()
        assertEquals(4, again.state.value.waiting)
        assertTrue("same time frame", again.begin(today, 30, 1439, "Main room"))
        assertEquals(3, again.state.value.marks.size)
        assertEquals(2, again.state.value.marks.count { it.value.present })
        launch()
        again.sendNow() // what the background job does
        assertEquals(0, again.state.value.waiting)
        until("the other phone sends too") { b.state.value.waiting == 0 && b.state.value.online }
        assertTrue(again.state.value.sessions.none { it.local } && !again.state.value.session!!.local)

        val st = JSONObject(pc("/a/state"))
        assertEquals("one session for the building", 1, st.getJSONArray("sessions").length())
        assertEquals("one entry a person", 3, people().size)
        assertTrue("each under a phone's code: ${people()}", people().all { it.matches(Regex("Unknown-[A-Z]\\d-0\\d")) })
        val marks = org.json.JSONArray(pc("/a/marks?session=" + st.getJSONArray("sessions").getJSONObject(0).getString("id")))
        assertEquals("the correction by hand stands", 2, marks.map { getBoolean("present") }.count { it })
        assertTrue(File(RuntimeEnvironment.getApplication().filesDir, "debug.txt").exists().not())
        b.stop()
    }

    /** A face nobody can settle waits on the PC, uncounted, until someone decides. */
    @Test fun unsureFaceIsReviewed() = runBlocking {
        val a = phone("e"); a.load(); a.pair(pairCode(), "Phone 1"); a.start()
        until("online") { a.state.value.online }
        a.begin(dayAndMinute(a.now()).first.toString(), 0, 1439, "Main room")
        val f = room(listOf(0), 0)
        val v = faces.describe(f, faces.find(f).single())
        // Two registered people who both look a little like this face.
        val odd = FloatArray(v.size) { if (it % 2 == 0) 1f else -1f }
        fun near(k: Float) = Faces.unit(FloatArray(v.size) { v[it] + k * odd[it] / kotlin.math.sqrt(v.size.toFloat()) })
        for ((n, k) in listOf("Ann Lee" to 1.9f, "Bea Lee" to 1.95f)) a.register(Repo.newId(), n, "", "", listOf(near(k)), faces.photo(f, faces.find(f).single()), true)
        until("both known") { a.state.value.people.size == 2 }
        val t = look(a, listOf(0), 0, 14)
        println("likeness: " + a.state.value.people.map { Faces.same(it.faces[0], v) })
        assertEquals(0, a.state.value.marks.size)
        assertEquals("the phone says so", 1, t.tracks.count { it.unclear })
        t.rest().forEach { a.unclear(a.state.value.session!!.id, it) }
        until("sent") { a.state.value.waiting == 0 && a.state.value.reviews == 1 }
        val r = org.json.JSONArray(pc("/a/reviews")).getJSONObject(0)
        pc("/a/review", JSONObject().put("id", r.getString("id")).put("person", r.getString("maybe")))
        until("counted") { a.state.value.marks.count { it.value.present } == 1 && a.state.value.reviews == 0 }
        a.stop()
    }

    /** Too fast for a name: a person decides on the PC. Two looks far apart in the picture are still two looks. */
    @Test fun walkingPastTooFast() {
        fun at(x: Int): Frame {
            val b = Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(Color.rgb(120, 130, 140)) }.drawBitmap(BitmapFactory.decodeFile(shots[0][0].path), null, Rect(x, 300, x + 280, 580), null)
            return b.frame()
        }
        val left = at(20); val right = at(620); val gone = Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888).frame()
        val ann = Person("a", "Ann", "", "", "regular", listOf(faces.describe(left, faces.find(left).single())))
        fun walk(people: List<Person>, vararg f: Frame): Tracker.Seen {
            val t = Tracker(faces); var now = 0L
            val all = (f.toList() + List(5) { gone }).map { t.update(it, faces.find(it), Matcher(people), now).also { now += 500 } } + t.update(gone, emptyList(), Matcher(people), now + 6000)
            assertTrue("nothing is reported twice", t.rest().isEmpty())
            return Tracker.Seen(all.flatMap { it.known }, all.flatMap { it.fresh }, all.flatMap { it.unclear })
        }
        walk(listOf(ann), left).let { assertEquals("one look is not a name", 0, it.known.size); assertEquals(1, it.unclear.size) }
        walk(listOf(ann), left, right).let { assertEquals(listOf(ann), it.known); assertEquals("counted, so nothing to review", 0, it.unclear.size) }
        walk(emptyList(), left, right).let { assertEquals("one person, one question", 1, it.unclear.size); assertEquals(0, it.fresh.size) }
    }

    @Test fun oneFrontPhotoIsEnough() {
        fun big(f: File) = Bitmap.createScaledBitmap(BitmapFactory.decodeFile(f.path), 720, 720, true).frame()
        val c = Capture(faces)
        assertEquals("Look at the camera", c.ask())
        assertEquals("Point the camera at one face", c.add(Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888).frame()))
        val front = shots.flatMapIndexed { i, l -> l.map { i to it } }.first { (_, f) -> faces.find(big(f)).let { l -> l.size == 1 && kotlin.math.abs(l[0].turn) < 0.15f } }
        assertEquals("Hold still", c.add(big(front.second)))
        assertEquals("Photo taken", c.add(big(front.second)))
        assertNotNull(c.photo)
        // That one photo is enough to be recognised in another one.
        val ann = Person("a", "Ann", "", "", "regular", listOf(c.look!!))
        val again = shots[front.first].filter { it != front.second }.map { big(it) }.map { f -> Matcher(listOf(ann)).match(faces.describe(f, faces.find(f).maxBy { it.w })) }
        assertTrue(again.any { it is Matcher.Known })
    }
}
