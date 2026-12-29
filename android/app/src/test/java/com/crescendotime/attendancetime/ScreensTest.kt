package com.crescendotime.attendancetime

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens every page in light and dark. With ATT_SHOTS set to a folder it also saves pictures of them. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest(private val dark: Boolean) {
    companion object { @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}") fun modes() = listOf(false, true) }

    @get:Rule val ui = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val photo: File? = System.getenv("ATT_FACES")?.let { File(it, "05_0.jpg") }?.takeIf { it.exists() }
    private val today = LocalDate.now()

    private val rooms = Plan(listOf(Room("Main room", "\u2615"), Room("Balcony", "\uD83C\uDF3F"), Room("Music studio", "\uD83C\uDFB5")), "", 480, 600)

    private fun repo(): Repo {
        val ctx = RuntimeEnvironment.getApplication()
        val names = "Aisha Rahman,Andi Pratama,Bea Santos,Carlo Reyes,Dewi Lestari,Elena Cruz,Farid Hakim,Grace Tan,Hana Kim,Ivan Mendoza,Joy Navarro,Kevin Lim".split(',')
        val people = names.mapIndexed { i, n -> Person("p$i", n, "1998-05-14", if (i % 2 == 0) "female" else "male", "regular", emptyList(), true, num = i + 1L) } + (1..2).map { Person("u$it", "Unknown-$it", "", "male", "new", emptyList(), true, num = 20L + it) }
        val at = today.atTime(8, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val x = Session("s", today.toString(), 0, 1439, "Main room", false, 12)
        val marks = people.filterIndexed { i, _ -> i != 4 && i != 9 }.mapIndexed { i, p -> p.id to Mark(p.id, true, at + i * 97_000, if (i % 3 == 0) "Phone 2" else "Phone 1", false) }.toMap()
        return Repo(ctx, Vault(ctx.filesDir) { SecretKeySpec(ByteArray(32), "AES") }).apply {
            fill(AppState(true, Link("192.168.1.20", 1, "0".repeat(64), "t", "Phone 1", "Front desk PC"), true, null, people, false, 3,
                (1..4L).map { x.copy(id = "o$it", date = today.minusDays(it).toString(), start = 480, end = 600, count = 14 - it.toInt()) }, x, marks), photo?.let { f -> people.associate { it.id to f.readBytes() } } ?: emptyMap())
            fill(state.value.copy(plan = rooms), emptyMap())
        }
    }

    private fun shot(name: String, dialog: Boolean = false) {
        ui.waitForIdle()
        val w = if (dialog) org.robolectric.shadows.ShadowDialog.getLatestDialog().window!! else ui.activity.window
        val b = Bitmap.createBitmap(w.decorView.width, w.decorView.height, Bitmap.Config.ARGB_8888)
        var done = false
        android.view.PixelCopy.request(w, b, { done = true }, android.os.Handler(android.os.Looper.getMainLooper()))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        check(done)
        System.getenv("ATT_SHOTS")?.let { d -> File(d).mkdirs(); File(d, "${if (dark) "dark" else "light"}-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun open(page: String, repo: Repo = repo()): Repo {
        val pic = photo?.let { BitmapFactory.decodeFile(it.path) } ?: Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        val room = Bitmap.createScaledBitmap(pic, 960, 960, true).let { p -> Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).apply { drawColor(Color.rgb(120, 128, 138)); drawBitmap(p, 0f, 40f, null) } } }
        val faces = Faces { File("src/main/assets/$it").readBytes() }
        ui.setContent {
            CompositionLocalProvider(LocalCamera provides { m, onFrame ->
                Image(room.asImageBitmap(), null, m, contentScale = ContentScale.Crop)
                LaunchedEffect(Unit) { withContext(Dispatchers.Default) { repeat(8) { onFrame(room.frame()); delay(20) } } }
            }) { AppTheme(dark) { Root(repo, faces, page) } }
        }
        return repo
    }

    @Test fun home() {
        val r = open("home"); shot("home")
        // Only the room can be chosen here: the date and time are the server's.
        ui.onAllNodesWithText("8:00 till 10:00").onFirst().assertExists()
        ui.onNode(hasContentDescription("Choose the room")).performScrollTo().performClick()
        ui.onNodeWithText("Balcony").performScrollTo()
        shot("home-rooms")
        ui.onNodeWithText("Date").assertDoesNotExist()
        ui.onNodeWithText("Balcony").performClick()
        ui.onNodeWithText("Balcony").assertExists()
        ui.onNodeWithText("Music studio").assertDoesNotExist()
        assertTrue(r.room == "Balcony")
        ui.onNodeWithText("Export to Excel").assertDoesNotExist()
        ui.onNodeWithText("Records").performScrollTo(); shot("home-scrolled")
        ui.onNodeWithText("Add a person").assertExists()
        ui.onNodeWithText("Front desk PC").assertExists()
        ui.onNodeWithText("Made by Crescendo", substring = true).performScrollTo(); shot("home-support")
        listOfNotNull("Ko-fi", "PayPal".takeIf { BuildConfig.SELF_UPDATE }, "Reddit").forEach { ui.onNode(hasContentDescription(it)).assertExists() }
    }

    @Test fun backFindsThePageWhereItWasLeft() {
        open("home")
        val card = ui.onNodeWithText("Front desk PC").performScrollTo()
        fun top() = ui.onNodeWithText("Front desk PC").getUnclippedBoundsInRoot().top
        val was = top()
        card.performClick()
        ui.onNodeWithText("Unpair this phone").assertExists()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Front desk PC").assertIsDisplayed()
        assertTrue("the page moved from $was to ${top()}", top() == was)
    }

    @Test fun backTwiceToExit() {
        ui.mainClock.autoAdvance = false
        open("home"); ui.mainClock.advanceTimeBy(500)
        fun press() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle(); ui.mainClock.advanceTimeBy(200) }
        press(); check(!ui.activity.isFinishing) { "one back closed the app" }
        ui.onNodeWithText("Go back again to exit").assertExists(); shot("exit")
        ui.mainClock.advanceTimeBy(3000); ui.onNodeWithText("Go back again to exit").assertDoesNotExist()
        press(); check(!ui.activity.isFinishing) { "a late second back closed the app" }
        press(); check(ui.activity.isFinishing) { "two quick backs did not close the app" }
    }

    @Test fun backTwiceToStopCounting() {
        ui.mainClock.autoAdvance = false
        // A session that lasts all day: "Start counting" is off once the end time has passed.
        open("home", repo().apply { fill(state.value.copy(plan = rooms.copy(from = 0, till = 24 * 60)), emptyMap()) }); ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("Start counting").performClick()
        // The PC in this test does not exist. How long the phone takes to find that out depends on the network.
        for (i in 1..400) { if (ui.onAllNodesWithText("Finish").fetchSemanticsNodes().isNotEmpty()) break; Thread.sleep(50); ui.mainClock.advanceTimeBy(50) }
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("Finish").assertExists()
        fun press() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle(); ui.mainClock.advanceTimeBy(200) }
        press(); ui.onNodeWithText("Finish").assertExists(); ui.onNodeWithText("Go back again to stop counting").assertExists()
        ui.mainClock.advanceTimeBy(3000)
        ui.onNode(hasContentDescription("Stop and go back")).performClick(); ui.mainClock.advanceTimeBy(200); ui.onNodeWithText("Finish").assertExists()
        press(); ui.mainClock.advanceTimeBy(400); ui.onNodeWithText("Finish").assertDoesNotExist(); check(!ui.activity.isFinishing) // after the page has slid out
    }

    @Test fun pickWhoItIs() {
        open("edit:u1"); ui.onNodeWithText("Already registered?").performScrollTo().performClick()
        Thread.sleep(400); shot("same")
        ui.onNode(hasContentDescription("Search")).performTextInput("grace")
        ui.onNodeWithText("Aisha Rahman").assertDoesNotExist()
        ui.onNodeWithText("Grace Tan").performClick()
        ui.onNodeWithText("Is this Grace Tan?").assertExists(); Thread.sleep(400); shot("same-ask", true)
        ui.onNodeWithText("No").performClick(); ui.onNodeWithText("Is this Grace Tan?").assertDoesNotExist()
    }

    @Test fun namesSuggested() {
        fun p(id: String, name: String, born: String, n: Long) = Person(id, name, born, "female", "regular", listOf(floatArrayOf(1f, 0f)), true, num = n)
        val people = listOf(p("a", "Mara Anthea", "2001-07-19", 2), p("m", "Mara Maclang", "1998-03-03", 1), p("r", "Reina Tanaka", "", 3), p("t", "Tanaka Mara", "1995-11-08", 4), p("u", "Unknown-K7-01", "", 5))
        // ATT_DRAWN is a folder of drawn faces named after these people, for pictures of the page.
        val photos = people.mapIndexed { i, x ->
            x.id to (System.getenv("ATT_DRAWN")?.let { File(it, "${x.name}.jpg") }?.takeIf { it.exists() }?.readBytes() ?: java.io.ByteArrayOutputStream().also { o ->
                Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.HSVToColor(floatArrayOf(i * 70f, 0.5f, 0.8f))) }.compress(Bitmap.CompressFormat.JPEG, 90, o)
            }.toByteArray())
        }.toMap()
        val made = repo().apply { fill(state.value.copy(people = people, marks = emptyMap()), photos) }
        open("edit:u", made)
        ui.onNode(hasContentDescription("Name")).performScrollTo().performTextInput("mara")
        ui.onNodeWithText("Mara Maclang").assertExists(); ui.onNodeWithText("Tanaka Mara").assertExists()
        ui.onNodeWithText("Reina Tanaka").assertDoesNotExist()
        Thread.sleep(600); shot("suggest")
        ui.onNodeWithText("Mara Anthea").performScrollTo().performClick()
        ui.onNodeWithText("Is this Mara Anthea?").assertExists(); Thread.sleep(600); shot("suggest-ask", true)
        ui.onNodeWithText("No").performClick(); ui.onNodeWithText("Is this Mara Anthea?").assertDoesNotExist()
    }

    @Test fun photosInPeople() {
        fun p(id: String, name: String, n: Long, pic: Boolean = true) = Person(id, name, "", "female", "regular", emptyList(), pic, num = n)
        val people = listOf(p("a", "Mara Anthea", 2), p("m", "Mara Maclang", 1), p("n", "No Photo", 6, false), p("r", "Reina Tanaka", 3), p("t", "Tanaka Mara", 4), p("u", "Unknown-K7-01", 5))
        val photos = people.filter { it.hasPhoto }.mapIndexed { i, x ->
            x.id to (System.getenv("ATT_DRAWN")?.let { File(it, "${x.name}.jpg") }?.takeIf { it.exists() }?.readBytes() ?: java.io.ByteArrayOutputStream().also { o ->
                Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.HSVToColor(floatArrayOf(i * 70f, 0.5f, 0.8f))) }.compress(Bitmap.CompressFormat.JPEG, 90, o)
            }.toByteArray())
        }.toMap()
        open("people", repo().apply { fill(state.value.copy(people = people), photos) })
        Thread.sleep(800); shot("people-photos")
        ui.onNodeWithText("NP").assertExists(); ui.onNodeWithText("MA").assertDoesNotExist()
    }

    @Test fun mostAlikeFirst() {
        fun p(id: String, name: String, vararg v: Float) = Person(id, name, "", "", "regular", listOf(v), false)
        val u = p("u", "Unknown-3", 1f, 0f)
        check(alike(u, listOf(u, p("v", "Unknown-4", 1f, 0f), p("a", "Ana", 0f, 1f), p("b", "Bo", 0.9f, 0.1f), Person("c", "Cy", "", "", "regular", emptyList(), false))).map { it.id } == listOf("b", "a", "c"))
    }

    /** Things worth pointing out, and a roll call with some still missing. */
    private fun Repo.lively(found: Int = 9, ended: Boolean = false): Repo {
        val l = state.value.people.filter { state.value.marks[it.id]?.present == true && !it.unknown }
        val t = today.atTime(10, 40).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        extra.fill(ExtraState(Roll("r", t, if (ended) t + 200_000 else 0, "Front desk PC", l.mapIndexed { i, p -> p.id to RollPerson(p.id, true, i < found, t + i * 9_000, if (i % 3 == 0) "Phone 2" else "Phone 1", i == 4) }.toMap()), l.map { it.id }.toSet(), true,
            Moments(setOf("p4", "p9", "p1"), mapOf("p0" to 9), mapOf("p9" to Away(today.minusDays(9), 5)), listOf(Birthday("p2", today), Birthday("p7", today.plusDays(3))))))
        return this
    }

    @Test fun moments() { open("moments", repo().lively()); shot("moments") }
    @Test fun rollEnded() { open("roll", repo().lively(8, true)); shot("roll-ended") }
    @Test fun rollRunning() { open("roll", repo().lively(7)); Thread.sleep(1500); shot("roll"); ui.onNode(hasContentDescription("Ivan", substring = true)).assertDoesNotExist(); ui.onNodeWithText("End roll call").performClick(); ui.onNodeWithText("End the roll call?").assertExists() }
    @Test fun rollDone() { open("roll", repo().lively(12)); Thread.sleep(1500); ui.mainClock.advanceTimeBy(2000); shot("roll-done"); ui.onNodeWithText("Everyone is accounted for").assertExists() }
    @Test fun together() {
        val r = open("home", repo().lively()); ui.onNodeWithText("Everyone together").performScrollTo(); shot("home-together")
        ui.onNodeWithText("Roll call is running").performClick(); ui.onNodeWithText("End roll call").assertExists()
        check(r.extra.state.value.roll!!.ended == 0L)
    }
    @Test fun cheerWhileCounting() {
        ui.mainClock.autoAdvance = false
        val r = repo().lively()
        ui.setContent { AppTheme(dark) { androidx.compose.foundation.layout.Box { CheerBanner(r, listOf("p9")) } } }
        ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithText("Welcome back, Ivan", useUnmergedTree = true).assertExists()
        shot("cheer")
    }

    @Test fun people() {
        open("people"); shot("people")
        ui.onAllNodesWithContentDescription("Photo of Unknown-1").onLast().performClick()
        ui.waitUntil(5000) { photo == null || ui.onAllNodes(hasContentDescription("Photo of Unknown-1")).fetchSemanticsNodes().size > 1 }
        shot("photo", true)
    }

    @Test fun result() { open("result"); shot("result") }
    @Test fun edit() { open("edit:u1"); Thread.sleep(300); shot("edit") }

    @Test fun server() { open("server"); shot("server"); ui.onNodeWithText("Debug logging").performClick(); shot("server-debug"); ui.onNodeWithText("Debug logging").performClick() }

    @Test fun pair() { open("home", repo().apply { fill(AppState(loaded = true), emptyMap()) }); shot("pair") }

    @Test fun scan() {
        assumeTrue(photo != null)
        val r = open("scan")
        ui.waitUntil(20000) { r.state.value.people.size > 14 }
        Thread.sleep(500); shot("scan")
    }

    @Test fun add() { assumeTrue(photo != null); open("add"); Thread.sleep(3000); shot("add") }
}
