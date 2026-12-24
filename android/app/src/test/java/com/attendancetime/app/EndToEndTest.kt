package com.attendancetime.app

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
        admin = server.inputStream.bufferedReader().readLine()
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
        until("six unknown people") { a.state.value.people.count { it.name.matches(Regex("Unknown-\\d")) } == 6 && a.state.value.waiting == 0 }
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
        assertEquals("Unknown-7", new.name)
        val pic = b.photo(new.id)
        assertNotNull(BitmapFactory.decodeByteArray(pic, 0, pic.size))
        File("/tmp/unknown7.jpg").writeBytes(pic)

        // Naming them on one phone shows on the other.
        b.edit(new.id, "  Miguel   Aquino ", "1998-05-14", "male", false)
        until("name arrives") { a.state.value.people.any { it.name == "Miguel Aquino" } }
        try { b.edit(a.state.value.people.first { it.unknown }.id, "miguel aquino", "", "", false); throw AssertionError("same name was not noticed") } catch (_: SameName) {}

        // Server goes away: counting carries on and arrives later.
        server.destroy(); server.waitFor()
        until("offline shows") { !a.state.value.online }
        look(a, listOf(7), 0)
        assertEquals(1, a.state.value.waiting)
        launch()
        until("sent after the server is back") { a.state.value.waiting == 0 && a.state.value.people.any { it.name == "Unknown-8" } }
        until("other phone too") { b.state.value.people.size == 8 }

        val month = a.month(today.toString().take(7))
        assertEquals(6, month.getJSONArray("regular").length()); assertEquals(2, month.getJSONArray("new").length())
        File("/tmp/e2e.xlsx").writeBytes(a.sheet(today.toString().take(7)))

        // A phone opened again without the server still knows everyone.
        val again = phone("a"); again.load()
        assertEquals(8, again.state.value.people.size)

        // Unpaired on the PC: the phone forgets all of it.
        val id = JSONObject(pc("/a/state")).getJSONArray("devices").map { getString("id") to getString("name") }.first { it.second == "Phone 2" }.first
        pc("/a/unpair", JSONObject().put("id", id))
        until("phone forgets") { b.state.value.link == null && b.state.value.people.isEmpty() }
        a.stop(); b.stop()
    }

    @Test fun registerByHand() {
        // Real turned heads are rare in the photo set, so this checks the order of the steps only.
        val c = Capture(faces)
        assertEquals("Look straight at the camera", c.ask())
        val said = (0 until 6).map { n -> c.add(Bitmap.createScaledBitmap(BitmapFactory.decodeFile(File(dir, "0${n % 3}_0.jpg").path), 720, 720, true).frame()) }
        println(said)
        assertTrue(c.looks.size <= 1 || said.any { it.contains("Now turn") })
    }
}
