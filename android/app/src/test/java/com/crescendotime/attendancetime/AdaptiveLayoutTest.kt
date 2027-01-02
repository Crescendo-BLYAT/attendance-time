package com.crescendotime.attendancetime

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import javax.crypto.spec.SecretKeySpec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun testRepo(): Repo {
    val ctx = RuntimeEnvironment.getApplication()
    val today = LocalDate.now()
    val rooms = Plan(listOf(Room("Main room", "\u2615"), Room("Balcony", "\uD83C\uDF3F")), "", 0, 1439)
    val names = "Aisha Rahman,Andi Pratama,Bea Santos,Carlo Reyes,Dewi Lestari,Elena Cruz".split(',')
    val people = names.mapIndexed { i, n -> Person("p$i", n, "1998-05-14", if (i % 2 == 0) "female" else "male", "regular", emptyList(), false, num = i + 1L) } +
        Person("u1", "Unknown-1", "", "male", "new", emptyList(), false, num = 21L)
    val at = today.atTime(8, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val x = Session("s", today.toString(), 0, 1439, "Main room", false, 6)
    val marks = people.filterIndexed { i, _ -> i != 4 }.mapIndexed { i, p -> p.id to Mark(p.id, true, at + i * 97_000, "Phone 1", false) }.toMap()
    return Repo(ctx, Vault(ctx.filesDir) { SecretKeySpec(ByteArray(32), "AES") }).apply {
        fill(AppState(true, Link("192.168.1.20", 1, "0".repeat(64), "t", "Phone 1", "Front desk PC"), true, null, people, false, 1, listOf(x), x, marks, plan = rooms), emptyMap())
        val rollPeople = people.filter { !it.unknown }.mapIndexed { i, p -> p.id to RollPerson(p.id, true, i < 3, at + i * 9_000, "Phone 1", false) }.toMap()
        extra.fill(ExtraState(Roll("r", at, 0, "Phone 1", rollPeople), rollPeople.keys, true, Moments()))
    }
}

private fun openPage(ui: androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>, page: String, repo: Repo = testRepo()) {
    val blank = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
    val faces = Faces { File("src/main/assets/$it").readBytes() }
    ui.setContent {
        CompositionLocalProvider(LocalCamera provides { m, _ ->
            Image(blank.asImageBitmap(), null, m, contentScale = ContentScale.Crop)
        }) { AppTheme(false) { Root(repo, faces, page) } }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w844dp-h390dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LandscapeLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun home() {
        openPage(ui, "home")
        ui.onNode(hasContentDescription("Attendance Time")).assertExists()
        ui.onNodeWithText("Start counting").performScrollTo().assertIsDisplayed()
    }

    @Test fun people() { openPage(ui, "people"); ui.onNodeWithText("People").assertIsDisplayed() }
    @Test fun result() { openPage(ui, "result"); ui.onNodeWithText("Who was here").assertIsDisplayed() }
    @Test fun moments() { openPage(ui, "moments"); ui.onNodeWithText("Moments").assertIsDisplayed() }
    @Test fun pair() { openPage(ui, "home", testRepo().apply { fill(AppState(loaded = true), emptyMap()) }); ui.onNodeWithText("Pair with server").assertIsDisplayed() }
    @Test fun edit() { openPage(ui, "edit:u1"); ui.onNodeWithText("Save").assertIsDisplayed() }
    @Test fun same() { openPage(ui, "same:u1"); ui.onNodeWithText("Who is this?").assertIsDisplayed() }
    @Test fun roll() { openPage(ui, "roll"); ui.onNodeWithText("End roll call").assertIsDisplayed() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun home() {
        openPage(ui, "home")
        ui.onNode(hasContentDescription("Attendance Time")).assertExists()
        ui.onNodeWithText("Start counting").performScrollTo().assertIsDisplayed()
    }

    @Test fun people() { openPage(ui, "people"); ui.onNodeWithText("People").assertIsDisplayed() }
    @Test fun result() { openPage(ui, "result"); ui.onNodeWithText("Who was here").assertIsDisplayed() }
    @Test fun moments() { openPage(ui, "moments"); ui.onNodeWithText("Moments").assertIsDisplayed() }
    @Test fun pair() { openPage(ui, "home", testRepo().apply { fill(AppState(loaded = true), emptyMap()) }); ui.onNodeWithText("Pair with server").assertIsDisplayed() }
    @Test fun edit() { openPage(ui, "edit:u1"); ui.onNodeWithText("Save").assertIsDisplayed() }
    @Test fun same() { openPage(ui, "same:u1"); ui.onNodeWithText("Who is this?").assertIsDisplayed() }
    @Test fun roll() { openPage(ui, "roll"); ui.onNodeWithText("End roll call").assertIsDisplayed() }
}
