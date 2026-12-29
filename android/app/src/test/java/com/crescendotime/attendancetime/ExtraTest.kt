package com.crescendotime.attendancetime

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Random
import javax.crypto.spec.SecretKeySpec

/** Roll calls between two phones and the real server, with made-up faces. The parts with a server need ATT_SERVER. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExtraTest {
    private val data = File.createTempFile("att", "").apply { delete(); mkdirs() }
    private var server: Process? = null
    private lateinit var admin: String
    private val phones = ArrayList<Repo>()

    private fun launch() { server = ProcessBuilder(System.getenv("ATT_SERVER"), "-headless", "-data", data.path, "-port", "18797").redirectErrorStream(true).start(); admin = server!!.inputStream.bufferedReader().lineSequence().first { it.startsWith("http") } }
    private fun halt() { server?.destroy(); server?.waitFor(); server = null }
    @After fun down() { phones.forEach { it.stop() }; halt(); data.deleteRecursively() }

    private fun pc(path: String, body: JSONObject?): JSONObject {
        val c = URL(admin.substringBefore("/#") + path).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        c.setRequestProperty("X-Token", admin.substringAfter('#')); if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
        return JSONObject(c.inputStream.use { it.readBytes() }.decodeToString())
    }

    private fun repo(name: String, uptime: (() -> Long)? = null): Repo {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val vault = Vault(File(ctx.filesDir, name).apply { mkdirs() }) { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        return (if (uptime == null) Repo(ctx, vault) else Repo(ctx, vault, uptime = uptime)).also { phones += it }
    }

    private suspend fun phone(name: String) = repo(name).apply { load(); pair(PairCode(listOf("127.0.0.1"), 18797, null, Api.cleanCode(pc("/a/pair", JSONObject()).getString("code"))), name); start() }
    private suspend fun until(what: String, ok: () -> Boolean) { repeat(500) { if (ok()) return; delay(50) }; throw AssertionError("waited too long: $what") }
    private fun face(n: Long) = Random(n).let { r -> Faces.unit(FloatArray(128) { r.nextGaussian().toFloat() }) }
    private fun Repo.roll() = extra.state.value.roll

    @Test fun rollCall() = runBlocking {
        assumeTrue(System.getenv("ATT_SERVER") != null)
        launch()
        val a = phone("a"); val b = phone("b")
        until("both online") { a.state.value.online && b.state.value.online }
        val p = (0..4).map { a.register(Repo.newId(), "Person $it", "", "male", listOf(face(it.toLong())), ByteArray(0), false) }
        val day = dayAndMinute(a.now()).first.toString()
        a.begin(day, 0, 1439, "Hall")
        a.counted(p.take(4)) // the fifth is not here today
        until("the other phone knows who is here") { b.extra.state.value.here.size == 4 && b.state.value.people.size == 5 }

        // Started on one, it runs on both, and each sees what the other finds.
        a.extra.startRoll()
        until("b sees it") { b.roll()?.expected?.size == 4 }
        assertEquals(1, b.extra.found(listOf(p[0].id)))
        until("a sees who b found") { a.roll()!!.people[p[0].id]!!.found }
        assertEquals(0, a.extra.found(listOf(p[0].id)))
        a.extra.byHand(p[0].id, false)
        until("taken off on b") { !b.roll()!!.people[p[0].id]!!.found }
        assertEquals("the camera leaves it alone", 0, b.extra.found(listOf(p[0].id)))

        // The PC goes out of reach. Both go on alone, one of them is closed and opened again.
        halt()
        until("offline") { !a.state.value.online && !b.state.value.online }
        a.extra.found(listOf(p[1].id)); b.extra.found(listOf(p[2].id, p[4].id))
        delay(500); b.stop()
        val b2 = repo("b"); b2.load()
        assertTrue(b2.roll()!!.people[p[2].id]!!.found)
        launch(); b2.start()
        until("both lists come together") { listOf(a, b2).all { r -> r.roll()!!.people.values.filter { it.found }.map { it.person }.toSet() == setOf(p[1].id, p[2].id, p[4].id) } }
        assertEquals(setOf(p[0].id, p[3].id), a.roll()!!.missing.map { it.person }.toSet())
        assertTrue(!a.roll()!!.people[p[4].id]!!.expected)

        a.extra.byHand(p[0].id, true); a.extra.byHand(p[3].id, true); a.extra.endRoll()
        until("ended on b too, with the last ones found") { b2.roll()!!.let { it.ended != 0L && it.missing.isEmpty() } }
        delay(1500)
        assertEquals("attendance untouched", 4, a.state.value.marks.count { it.value.present })

        // A whole roll call without the PC, sent later. One phone closed its own: the other's goes on.
        halt()
        until("offline again") { !a.state.value.online && !b2.state.value.online }
        a.extra.startRoll(); b2.extra.startRoll()
        assertEquals(4, a.roll()!!.missing.size)
        a.extra.found(listOf(p[1].id)); b2.extra.found(listOf(p[0].id)); delay(300)
        launch()
        until("one shared list") { a.roll()!!.id == b2.roll()!!.id && listOf(a, b2).all { it.roll()!!.missing.size == 2 } }
        pc("/a/roll", JSONObject().put("id", a.roll()!!.id).put("ended", 1))
        until("ended on the PC") { a.roll()!!.ended != 0L && b2.roll()!!.ended != 0L }
        assertEquals(2, a.roll()!!.missing.size)

        // Switched off on the PC, the phones stop noticing.
        pc("/a/notice", JSONObject().put("on", false)); a.extra.startRoll()
        until("off") { !b2.extra.state.value.noticing }
        a.unpair()
        assertNull(a.roll())
    }

    @Test fun tellsWhenSavedCountsAreSent() = runBlocking {
        assumeTrue(System.getenv("ATT_SERVER") != null)
        val app = RuntimeEnvironment.getApplication()
        val bar = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        launch()
        val a = phone("n")
        until("online") { a.state.value.online }
        val p = a.register(Repo.newId(), "Dewi Lestari", "", "female", listOf(face(1)), ByteArray(0), false)
        val day = dayAndMinute(a.now()).first.toString()
        halt(); until("offline") { !a.state.value.online }
        a.begin(day, 0, 1439, "Hall"); a.counted(listOf(p)); a.endCounting()
        until("saved") { a.state.value.waiting == 1 }
        a.stop()
        SendJob.send(app, a)
        assertEquals("the PC is still away", 0, bar.size())
        launch()
        SendJob.send(app, a)
        assertTrue(!a.state.value.unsent)
        assertEquals(1, bar.size())
        val n = bar.allNotifications[0]
        assertEquals("Saved counts sent", n.extras.getString("android.title"))
        assertTrue("no names on the lock screen", "Dewi" !in n.extras.getString("android.text")!!)
        bar.allNotifications.clear(); app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        SendJob.send(app, a)
        assertEquals("said once", 0, bar.size())

        // Unpaired on the PC while counts were waiting: they are gone, so nothing is claimed.
        a.start(); until("online again") { a.state.value.online }
        // Someone not counted yet: the phone takes no count for any day but today.
        val q = a.register(Repo.newId(), "Bea Santos", "", "female", listOf(face(2)), ByteArray(0), false)
        halt(); until("offline again") { !a.state.value.online }
        a.show(null); a.begin(day, 0, 1439, "Hall"); a.counted(listOf(q)); a.endCounting()
        until("saved again") { a.state.value.waiting == 1 }
        a.stop(); launch()
        val id = pc("/a/state", null).getJSONArray("devices").getJSONObject(0).getString("id")
        pc("/a/unpair", JSONObject().put("id", id))
        SendJob.send(app, a)
        assertNull(a.state.value.link)
        assertEquals(0, bar.size())
    }

    /** Moments follow the PC while the app stays open, and days and times are the PC's, not the phone's. */
    @Test fun followsTheServer() = runBlocking {
        assumeTrue(System.getenv("ATT_SERVER") != null)
        launch()
        var on = 0L // how long this phone says it has been on, on top of the real time
        val a = repo("m") { System.nanoTime() / 1_000_000 + on }.apply { load(); pair(PairCode(listOf("127.0.0.1"), 18797, null, Api.cleanCode(pc("/a/pair", JSONObject()).getString("code"))), "m"); start() }
        val b = phone("o")
        until("both online") { a.state.value.online && b.state.value.online }
        val born = dayAndMinute(a.now()).first.minusYears(20).toString()
        val p = b.register(Repo.newId(), "Reina Tanaka", "", "female", listOf(face(1)), ByteArray(0), false)
        until("a has her") { a.state.value.people.size == 1 }
        assertTrue(a.extra.state.value.moments.birthdays.isEmpty())
        b.edit(p.id, p.name, born, p.gender, true)
        until("a hears of the birthday without a restart") { a.extra.state.value.moments.birthdays.any { it.person == p.id } }

        val zone = java.util.TimeZone.getDefault()
        val here = dayAndMinute(a.now())
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Kiritimati"))
        try { assertEquals(here, dayAndMinute(a.now())) } finally { java.util.TimeZone.setDefault(zone) }

        // Out of reach, time goes on from what the PC last said, however the phone's own clock reads.
        halt(); until("offline") { !a.state.value.online }
        a.stop()
        val before = a.now(); on += 3_600_000
        assertTrue(a.now() - before in 3_600_000..3_605_000)
    }

    @Test fun cheers() {
        val day = LocalDate.of(2026, 12, 25)
        fun who(born: String = "", name: String = "Dewi Lestari") = Person("p", name, born, "", "regular", emptyList())
        val m = Moments(streak = mapOf("p" to 24), away = mapOf("p" to Away(LocalDate.of(2026, 12, 3), 5)))
        assertEquals("It's Dewi's birthday", cheer(who("1998-12-25"), day, ExtraState(moments = m))?.title)
        assertEquals("Welcome back, Dewi", cheer(who("1998-12-26"), day, ExtraState(moments = m))?.title)
        assertEquals("25 in a row for Dewi", cheer(who(), day, ExtraState(moments = Moments(streak = m.streak)))?.title)
        assertNull(cheer(who(), day, ExtraState()))
        assertNull(cheer(who(), day, ExtraState(noticing = false, moments = m)))
        assertNull(cheer(who(name = "Unknown-3"), day, ExtraState(moments = m)))
        assertTrue(isBirthday("2000-02-29", LocalDate.of(2026, 2, 28)) && isBirthday("2000-02-29", LocalDate.of(2028, 2, 29)) && !isBirthday("2000-02-29", LocalDate.of(2028, 2, 28)))
    }
}
