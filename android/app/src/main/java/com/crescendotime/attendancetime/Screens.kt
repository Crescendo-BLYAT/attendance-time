package com.crescendotime.attendancetime

import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.material3.Text
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import android.net.Uri
import android.content.ActivityNotFoundException
import android.Manifest
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.drop
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

// ---- moving between pages ----

/** [left] is told about each page that is closed for good, so it starts fresh next time. */
class Nav(val pages: SnapshotStateList<String>, private val left: (String) -> Unit, private val live: () -> Boolean = { true }) {
    fun go(p: String) { if (live() && pages.last() != p) pages += p }
    fun back() { if (live() && pages.size > 1) left(pages.removeAt(pages.lastIndex)) }
    fun swap(p: String) { if (live()) { left(pages[pages.lastIndex]); pages[pages.lastIndex] = p } }
    fun home() { while (live() && pages.size > 1) back() }
}

/** A page and how deep it is, which says which way to slide. */
private data class PageAt(val key: String, val depth: Int)

/**
 * A page that is opened slides in from the right over the one before it, and going back slides it
 * out to the right again. The page underneath moves a quarter as far. Between pairing and home the
 * two only fade.
 */
private fun slide(from: PageAt, to: PageAt): ContentTransform {
    if (from.key == "loading") return ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    if (from.depth == 0 || to.depth == 0) return ContentTransform(fadeIn(tween(250)), fadeOut(tween(200)), sizeTransform = null)
    val back = to.depth < from.depth
    return ContentTransform(
        slideInHorizontally(tween(300)) { if (back) -it / 4 else it },
        slideOutHorizontally(tween(300)) { if (back) it else -it / 4 },
        targetContentZIndex = to.depth.toFloat(), sizeTransform = null)
}

@Composable
fun Root(repo: Repo, faces: Faces, start: String = "home") {
    val s by repo.state.collectAsStateWithLifecycle()
    val x by repo.extra.state.collectAsStateWithLifecycle()
    // A page that another one covers keeps what it remembers, above all how far it was scrolled.
    val kept = rememberSaveableStateHolder()
    val nav = Nav(rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf(start) }, kept::removeState)
    val page = nav.pages.last()
    BackHandler(nav.pages.size > 1) { nav.back() }
    val exit = rememberTwice()
    BackHandler(nav.pages.size == 1 && !exit.armed) { exit.armed = true }
    if (s.link == null || page != "home") LightBars(s.link != null && (page == "scan" || page == "roll" && x.roll?.ended == 0L))
    LaunchedEffect(s.link == null) { if (s.loaded && s.link == null) nav.home() }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        val shown = when {
            !s.loaded -> PageAt("loading", 0)
            s.link == null -> PageAt("pair", 0)
            else -> PageAt(page, nav.pages.size)
        }
        AnimatedContent(shown, transitionSpec = { slide(initialState, targetState) }, contentKey = { it.key }, label = "page") { at ->
            // A page on its way out is still drawn for a moment. It must not turn pages any more.
            val here = Nav(nav.pages, kept::removeState) { transition.targetState == EnterExitState.Visible }
            kept.SaveableStateProvider(at.key) {
                Box(Modifier.fillMaxSize().background(C.bg)) {
                    when {
                        at.key == "loading" -> {}
                        at.key == "pair" -> PairPage(repo, null)
                        at.key == "scan" -> ScanPage(repo, faces, s, here)
                        at.key == "result" -> ResultPage(repo, s, here)
                        at.key == "roll" -> RollPage(repo, faces, s, here)
                        at.key == "moments" -> MomentsPage(repo, s, here)
                        at.key == "people" -> PeoplePage(repo, s, here)
                        at.key == "add" -> AddPage(repo, faces, here)
                        at.key == "update" -> UpdatePage(here)
                        at.key == "server" -> ServerPage(repo, s, here)
                        at.key.startsWith("same:") -> SamePage(repo, s, at.key.drop(5), here)
                        at.key.startsWith("edit:") -> EditPage(repo, s, at.key.drop(5), here)
                        else -> HomePage(repo, s, here)
                    }
                }
            }
        }
        Hint("Go back again to exit", exit, Alignment.BottomCenter)
    }
}

/** Going back by accident should not close anything, so the first time only says so. The second has to follow soon. */
class Twice { var armed by mutableStateOf(false) }

@Composable
fun rememberTwice(): Twice {
    val t = remember { Twice() }
    LaunchedEffect(t.armed) { if (t.armed) { delay(2500); t.armed = false } }
    return t
}

@Composable
fun BoxScope.Hint(text: String, twice: Twice, at: Alignment = Alignment.Center) {
    if (twice.armed) T(text, Modifier.align(at).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(bottom = 28.dp).clip(CircleShape).background(Color(0xFF262A3A)).padding(horizontal = 22.dp, vertical = 13.dp).semantics { liveRegion = LiveRegionMode.Assertive }, 16.sp, Color.White, FontWeight.SemiBold)
}

/** White status bar icons over the dark logo and the camera. The home page asks for them itself as it scrolls. */
@Composable
private fun LightBars(always: Boolean) {
    val view = LocalView.current
    val dark = C.dark
    SideEffect {
        (view.context as? android.app.Activity)?.window?.let {
            val c = WindowCompat.getInsetsController(it, view)
            c.isAppearanceLightStatusBars = !always && !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }
}

private fun why(e: Throwable) = e.message ?: "Something went wrong"

@Composable
private fun Notice(text: String?, done: () -> Unit) { if (text != null) Ask("Attendance Time", text, "OK", null, done, done) }

// ---- home ----

/** Slow at both ends, so neither the start nor the end of the fade shows as a line. */
private val SoftFade = Array(9) { val t = it / 8f; t to Color.Black.copy(alpha = 1 - t * t * (3 - 2 * t)) }

@Composable
fun HomePage(repo: Repo, s: AppState, nav: Nav) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var clock by remember { mutableLongStateOf(repo.now()) }
    LaunchedEffect(Unit) { while (true) { clock = repo.now(); delay(5000) } }
    val (today, minute) = dayAndMinute(clock)
    // The server sets the date and time. A set date that has gone by is today again.
    val date = s.plan.day.takeIf { it >= today.toString() } ?: today.toString()
    val from = s.plan.from
    val till = s.plan.till
    var picked by rememberSaveable { mutableStateOf(repo.room) }
    val room = remember(s.plan, picked) { repo.chosen(s.plan) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var sound by remember { mutableStateOf(repo.sound) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val day = LocalDate.parse(date)
    // A session opened again on the server can be counted in whatever the hours say.
    val again = s.sessions.firstOrNull { it.reopened && !it.closed && it.date == today.toString() }
    val same = s.sessions.filter { it.date == date && it.start == from && it.end == till }
    val problem = when {
        again != null -> null
        same.isNotEmpty() && same.all { it.closed } -> "Session has ended"
        day != today -> if (day < today) "Date has passed" else "Not today"
        minute >= till -> "End time has passed"
        else -> null
    }
    // How far the sign has collapsed into the title bar, from 0 to 1. Read while drawing, so scrolling does not rebuild the page.
    val bar = WindowInsets.statusBars.getTop(LocalDensity.current) + with(LocalDensity.current) { 55.dp.roundToPx() }
    var tall by remember { mutableIntStateOf(0) }
    val collapsed = { if (tall <= bar) 0f else (scroll.value / (tall - bar).toFloat()).coerceIn(0f, 1f) }
    val title = { ((collapsed() - 0.45f) / 0.35f).coerceIn(0f, 1f) }
    val small by remember(bar) { derivedStateOf { collapsed() > 0.3f } }
    LightBars(!small)

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sign = minOf(maxWidth, 600.dp, (maxHeight * 0.65f).coerceAtLeast(220.dp))
            // Tall status bars push the logo down so its name stays clear of them.
            val drop = (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - sign * 0.087f).coerceAtLeast(0.dp)
            val hero = sign + drop
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(hero).onSizeChanged { tall = it.height }.graphicsLayer {
                    alpha = (1 - collapsed() / 0.55f).coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.Offscreen
                }.drawWithContent {
                    drawContent()
                    // One long, soft fade over TIME into the page colour. It stays on the bottom edge while the sign moves behind it.
                    drawRect(Brush.verticalGradient(*SoftFade, startY = (drop + sign * 0.7f).toPx(), endY = size.height - 2), blendMode = BlendMode.DstIn)
                }.clipToBounds().background(Color.Black), Alignment.TopCenter) {
                    Image(painterResource(R.drawable.logo), "Attendance Time", Modifier.offset(y = drop).size(sign).graphicsLayer { translationY = scroll.value * 0.45f })
                }
                Column(Modifier.align(Alignment.CenterHorizontally).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
                    T("Everyone in the room, counted once", Modifier.fillMaxWidth(), 14.sp, C.sub, align = TextAlign.Center)
                    if (s.lost) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.bad.copy(alpha = 0.14f)).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Draw(Glyph.Computer, 20.dp, C.bad)
                        T("Server not reachable. Using its last rooms and time. Counts are sent later.", Modifier.weight(1f), 14.sp, C.bad)
                    }
                    Pill(problem ?: if (busy) "Starting" else "Start counting", Modifier.fillMaxWidth(), enabled = problem == null && !busy, glyph = Glyph.Camera) {
                        busy = true
                        scope.launch {
                            try { repo.begin(again?.date ?: date, again?.start ?: from, again?.end ?: till, room.name); nav.go("scan") } catch (e: IOException) { note = why(e) } finally { busy = false }
                        }
                    }
                    val context = LocalContext.current
                    val newer by repo.update.collectAsStateWithLifecycle()
                    newer?.let { v -> UpdateCard(v, version(context)) { nav.go("update") } }
                    Column {
                        val choose = { choosing = true }
                        Head("Session") { Chip("Choose room", label = "Choose the room", onClick = choose) }
                        Card {
                            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Choose the room", onClick = choose).defaultMinSize(minHeight = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                                RoomTile(room.icon)
                                Column(Modifier.weight(1f)) {
                                    T(room.name, size = 17.sp, weight = FontWeight.Bold, lines = 1)
                                    T(day.long(), size = 14.sp, color = C.sub)
                                    T("${hm(from)} till ${hm(till)}", size = 13.sp, color = C.sub)
                                }
                                Draw(Glyph.Next, 20.dp, C.sub, 2.1f)
                            }
                        }
                    }
                    TodayCard(repo, s, nav)
                    Column {
                        val u = s.people.count { it.unknown }
                        Head("People")
                        Card { Feature(Glyph.People, if (s.people.isEmpty()) "Nobody yet" else "${s.people.size - u} registered", if (s.people.isEmpty()) "New faces are added as you count" else if (u > 0) "$u unknown, waiting for a name" else "Everyone has a name", Modifier.clickable { nav.go("people") }, dot = if (s.people.isEmpty()) null else if (u > 0) Orange else Green) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) } }
                        Dashed("Add a person", Modifier.padding(top = 12.dp)) { nav.go("add") }
                    }
                    Column {
                        Head("Counting")
                        Card {
                            Toggle(Glyph.Sound, "Sound when counted", "Beep for each new person", sound) { sound = it; repo.sound = it }
                        }
                    }
                    Column {
                        Head("Server")
                        Card {
                            Feature(Glyph.Computer, s.link?.server ?: "", if (s.online) "Connected" else "Not connected", Modifier.clickable { nav.go("server") }, s.link?.host, if (s.online) Green else Orange, titleLines = 1) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) }
                        }
                    }
                    Column {
                        Head("Records")
                        Card {
                            if (s.sessions.isEmpty()) Item("No sessions yet")
                            s.sessions.take(8).forEach { x ->
                                Item(LocalDate.parse(x.date).long(), Modifier.clickable { repo.show(x); nav.go("result") }, "${hm(x.start)} till ${hm(x.end)}") { T("${x.count} present", size = 14.sp, color = C.sub) }
                                if (x.id != s.sessions.take(8).last().id) Line()
                            }
                        }
                    }
                    Column {
                        Head("Support")
                        SupportCard { url -> try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: ActivityNotFoundException) { note = "No app here can open $url" } }
                    }
                    val mine = remember { version(context) }
                    T("Made by Crescendo_BLYAT" + if (mine != null) " \u00B7 v$mine" else "", Modifier.fillMaxWidth().padding(top = 8.dp), 13.sp, C.sub, align = TextAlign.Center)
                    // Google Play wants the privacy policy inside the app as well as in the store listing
                    if (!BuildConfig.SELF_UPDATE) Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Crescendo-BLYAT/attendance-time/blob/main/docs/play/privacy-policy.md"))) } catch (e: ActivityNotFoundException) { note = "No app here can open the privacy policy" }
                    }, Alignment.Center) { T("Privacy policy", size = 13.sp, color = C.blue) }
                }
            }
        }
        // The logo becomes this small title.
        val bg = C.bg; val line = C.line
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(bg, alpha = title()); if (title() > 0.9f) drawRect(line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = 3.dp, bottom = 4.dp).height(48.dp)) {
                Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = title() }.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    T("Attendance", size = 20.sp, weight = FontWeight.Bold); Cup(); T("Time", size = 20.sp, weight = FontWeight.Bold)
                }
            }
        }
    }
    Notice(note) { note = null }
    if (choosing) RoomSheet(s.plan.rooms, room, { choosing = false }) { repo.room = it.name; picked = it.name }
}

private fun version(context: android.content.Context): String? = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()

/** A newer version is out. The same pastel red in light and dark, so it is not missed. */
@Composable
private fun UpdateCard(newer: String, have: String?, open: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xFFFFD3D6)).border(2.dp, Color(0xFFF59AA2), shape).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            WarnSign()
            Column(Modifier.weight(1f)) {
                T("Version $newer is out", size = 17.sp, color = Color(0xFF4A1015), weight = FontWeight.Bold)
                T((if (have != null) "You have $have. " else "") + "Update the server and every phone together.", size = 13.sp, color = Color(0xFF6D262D))
            }
        }
        Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(CircleShape).background(Color(0xFFB3262F)).clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 12.dp), Alignment.Center) {
            T("Get the update", size = 16.sp, color = Color.White, weight = FontWeight.SemiBold)
        }
    }
}

/** Our own warning sign, drawn like TailPrint Time's: the system one is pale and gets lost on the red. The same shape as the window's. */
@Composable
private fun WarnSign() {
    val triangle = remember { PathParser().parsePathString("M286 66C302 42 334 42 350 66L592 500C604 528 590 550 562 550H72C44 550 32 528 44 500Z").toPath() }
    val mark = remember { PathParser().parsePathString("M280 245C280 200 356 200 356 245L336 385C334 405 302 405 300 385Z").toPath() }
    Canvas(Modifier.size(48.dp, 43.5.dp)) {
        scale(size.width / 576, Offset.Zero) {
            translate(-30f, -40f) {
                drawPath(triangle, Color(0xFFFFD21F))
                drawPath(triangle, Color(0xFF7A3D00), style = Stroke(18f, join = StrokeJoin.Round))
                drawPath(mark, Color(0xFF24150D))
                drawCircle(Color(0xFF24150D), 37f, Offset(318f, 456f))
            }
        }
    }
}

/** A room's drawing, or its emoji where we have not drawn one. */
@Composable
private fun RoomTile(icon: String) = Box(Modifier.size(50.dp).clip(RoundedCornerShape(15.dp)).background(C.tint), Alignment.Center) {
    val art = RoomArt[icon.replace("\uFE0F", "")]
    when {
        art != null -> Image(painterResource(art), null, Modifier.size(34.dp))
        icon.isEmpty() -> Draw(Glyph.Calendar, 28.dp, C.onTint)
        else -> T(icon, size = 25.sp, lines = 1)
    }
}

/**
 * The server's rooms, in a panel from the bottom. The dialog draws behind the system bars, so the
 * panel reaches the screen's edge and its content stays above the navigation bar.
 */
@Composable
private fun RoomSheet(rooms: List<Room>, chosen: Room, close: () -> Unit, pick: (Room) -> Unit) = SlideUp(close) { leave ->
        val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        Column(Modifier.statusBarsPadding().fillMaxWidth().widthIn(max = 560.dp).clip(shape).background(C.card).border(1.dp, C.edge, shape).clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().padding(top = 20.dp, bottom = 18.dp)) {
            T("Which room is this phone in?", Modifier.padding(horizontal = 22.dp).semantics { heading() }, 17.sp, weight = FontWeight.SemiBold)
            Column(Modifier.weight(1f, false).padding(top = 8.dp).verticalScroll(rememberScrollState())) {
                rooms.forEach { r ->
                    Row(Modifier.fillMaxWidth().selectable(r == chosen, role = Role.RadioButton) { pick(r); leave() }.defaultMinSize(minHeight = 70.dp).padding(horizontal = 22.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        RoomTile(r.icon)
                        T(r.name, Modifier.weight(1f), 17.sp, weight = FontWeight.SemiBold, lines = 1)
                        if (r == chosen) Draw(Glyph.Check, 22.dp, C.blue, 2.3f)
                    }
                }
            }
            T(if (rooms.isEmpty()) "No rooms yet. They appear once the server is reached." else "The list, date and time come from the server.", Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp), 14.sp, C.sub)
        }
}

/**
 * A panel that slides up from the bottom while the page dims, and slides back down before it closes.
 * [panel] gets the way to close it. The dialog's own dim and animation are off, as they would jump.
 */
@Composable
private fun SlideUp(close: () -> Unit, panel: @Composable (leave: () -> Unit) -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val leave = { shown.targetState = false }
    LaunchedEffect(shown.isIdle, shown.currentState) { if (shown.isIdle && !shown.currentState && !shown.targetState) close() }
    Dialog(leave, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f); window?.setWindowAnimations(0) }
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = leave), Alignment.BottomCenter) {
            AnimatedVisibility(shown, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
            }
            AnimatedVisibility(shown, enter = slideInVertically(tween(250)) { it }, exit = slideOutVertically(tween(200)) { it }) { panel(leave) }
        }
    }
}

/**
 * The maker's donation links, on white chips so the logos read in light and dark.
 * Google Play (no SELF_UPDATE): one tip button, Ko-fi, and it says that a tip buys nothing.
 */
@Composable
private fun SupportCard(open: (String) -> Unit) = Card {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Image(painterResource(R.drawable.sticker), null, Modifier.size(52.dp))
            Column(Modifier.weight(1f)) {
                T("Free to use", size = 17.sp, weight = FontWeight.SemiBold)
                T("If it saves you a roll call by hand, buy me a coffee. " + if (BuildConfig.SELF_UPDATE) "Thank you!" else "Tips are 100% voluntary and unlock nothing in the app.", size = 14.sp, color = C.sub)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("Ko-fi", R.drawable.logo_kofi, "https://ko-fi.com/coffeetime_with_crescendo"),
                Triple("PayPal", R.drawable.logo_paypal, "https://paypal.me/CrescendoCoffeeTime"),
                Triple("Reddit", R.drawable.logo_reddit, "https://www.reddit.com/r/CrescendoTime/"),
            ).filter { BuildConfig.SELF_UPDATE || it.first != "PayPal" }.forEach { (name, logo, url) ->
                val shape = RoundedCornerShape(20.dp)
                Box(Modifier.weight(1f).height(60.dp).clip(shape).background(Color.White).border(1.dp, Color(0xFFD5DBE4), shape).clickable(role = Role.Button) { open(url) }.padding(14.dp), Alignment.Center) {
                    if (BuildConfig.SELF_UPDATE || name != "Ko-fi") Image(painterResource(logo), name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else Row(Modifier.wrapContentHeight(unbounded = true).semantics { contentDescription = name }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.tip_cup), null, Modifier.size(30.dp))
                        T("Tip the dev", size = 13.sp, color = Color(0xFF1C1B1F), weight = FontWeight.Bold, lines = 1)
                    }
                }
            }
        }
    }
}

// ---- pairing ----

private val qr = QRCodeReader()
fun readQr(f: Frame): String? {
    val y = ByteArray(f.w * f.h)
    for (r in 0 until f.h) for (c in 0 until f.w) { val p = r * f.stride + c * 4; y[r * f.w + c] = (((f.rgba[p].toInt() and 255) * 77 + (f.rgba[p + 1].toInt() and 255) * 150 + (f.rgba[p + 2].toInt() and 255) * 29) shr 8).toByte() }
    return runCatching { qr.decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(y, f.w, f.h, 0, 0, f.w, f.h, false))), mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))).text }.getOrNull().also { qr.reset() }
}

@Composable
fun PairPage(repo: Repo, done: (() -> Unit)?) {
    val s by repo.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf(Build.MODEL ?: "Phone") }
    var address by rememberSaveable { mutableStateOf("") }
    var askAddress by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(s.notice) }
    var last by remember { mutableStateOf("") }
    fun pair(get: suspend () -> PairCode?) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val p = get()
                if (p == null) { askAddress = true; error = "The PC was not found. Type its address, shown under the code." } else { repo.pair(p, name.trim().ifEmpty { "Phone" }); done?.invoke() }
            } catch (e: IOException) { error = why(e) } finally { busy = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(top = PageTop, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 18.dp)) {
            Box(Modifier.fillMaxWidth().height(290.dp).clip(CardShape).background(Color(0xFF20262F))) {
                CameraBox(Modifier.fillMaxSize()) { f ->
                    if (!busy) readQr(f)?.takeIf { it != last }?.let { t -> last = t; val p = PairCode.read(t); if (p == null) error = "That is not a pairing code from Attendance Server." else scope.launch { pair { p } } }
                }
                Canvas(Modifier.align(Alignment.Center).size(230.dp)) {
                    val r = 22.dp.toPx(); val l = 22.dp.toPx(); val w = size.width
                    val p = androidx.compose.ui.graphics.Path()
                    for ((cx, cy) in listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)) {
                        val x = cx * w; val y = cy * w; val dx = 1 - 2 * cx; val dy = 1 - 2 * cy
                        p.moveTo(x, y + dy * (r + l)); p.lineTo(x, y + dy * r); p.quadraticTo(x, y, x + dx * r, y); p.lineTo(x + dx * (r + l), y)
                    }
                    drawPath(p, Cyan, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            T("Scan the code on the PC", Modifier.fillMaxWidth().padding(top = 18.dp), 21.sp, weight = FontWeight.Bold, align = TextAlign.Center)
            T(error ?: "Open Attendance Server and choose Pair a phone. Both must be on the same Wi-Fi.", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp), 14.sp, if (error != null) C.bad else C.sub, align = TextAlign.Center)
            Head("Or type the code")
            Card {
                Field("Pairing code", code, "ABCD-2345", KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)) { code = it.take(9) }
                if (askAddress) { Line(); Field("PC address", address, "192.168.1.20") { address = it.trim() } }
                Line()
                Field("Name for this phone", name) { name = it.take(40) }
            }
            }
        }
        TitleBar("Pair with server", done)
        Floating {
            Pill(if (busy) "Pairing" else "Pair", Modifier.weight(1f), enabled = !busy && Api.cleanCode(code).length == 8, glyph = Glyph.Link) {
                pair {
                    val at = if (address.isNotBlank()) address.substringBefore(':') to (address.substringAfter(':', "").toIntOrNull() ?: 8787) else runInterruptible(Dispatchers.IO) { Api.find("*") }
                    at?.let { PairCode(listOf(it.first), it.second, null, Api.cleanCode(code)) }
                }
            }
        }
    }
}

@Composable
fun ServerPage(repo: Repo, s: AppState, nav: Nav) {
    var ask by remember { mutableStateOf(false) }
    var debug by remember { mutableStateOf(repo.debug) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(top = PageTop, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp)) {
            Card { Feature(Glyph.Computer, s.link?.server ?: "", if (s.online) "Connected" else "Not connected", dot = if (s.online) Green else Orange, titleLines = 1) }
            Card {
                Item("Address") { T(s.link?.host ?: "", size = 15.sp, color = C.sub) }; Line()
                Item("This phone") { T(s.link?.phone ?: "", Modifier.widthIn(max = 170.dp), 15.sp, C.sub, lines = 1) }
            }
            Card {
                Toggle(Glyph.Edit, "Debug logging", "Only needed when looking for a problem", debug) { debug = it; repo.debug = it }
                if (debug) { Line(); LinkRow("Share log") { scope.launch { share(context, "attendance-debug.txt", repo.debugText(), "text/plain") } } }
            }
            }
        }
        TitleBar("Server", nav::back)
        Floating { Pill("Unpair this phone", Modifier.weight(1f), main = false) { ask = true } }
    }
    if (ask) Ask("Unpair this phone?", if (s.waiting > 0) "${s.waiting} counts have not been sent yet and will be lost." else "It stops counting until it is paired again. Nothing on the PC is deleted.", "Unpair", "Cancel", { ask = false }) { ask = false; scope.launch { repo.unpair() } }
}

// ---- counting ----

@Composable
fun ScanPage(repo: Repo, faces: Faces, s: AppState, nav: Nav) {
    val session = s.session ?: run { LaunchedEffect(Unit) { nav.home() }; return }
    val tracker = remember { Tracker(faces) }
    val matcher = remember(s.people) { Matcher(s.people) }
    val live by rememberUpdatedState(s)
    val match by rememberUpdatedState(matcher)
    val recent = remember { mutableStateListOf<String>() }
    var boxes by remember { mutableStateOf<Pair<Pair<Int, Int>, List<Pair<Face, String?>>>>((3 to 4) to emptyList()) }
    var now by remember { mutableLongStateOf(repo.now()) }
    var broken by remember { mutableStateOf<String?>(null) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; tone?.release() } }
    LaunchedEffect(Unit) { while (true) { now = repo.now(); delay(1000) } }
    val (today, minute) = dayAndMinute(now)
    val before = !session.reopened && today.toString() == session.date && minute < session.start
    val over = repo.over(session, now)
    val counting by rememberUpdatedState(!before && !over)
    fun finish() { repo.endCounting(); nav.swap("result") }
    val leave = rememberTwice()
    fun back() { if (leave.armed) { repo.endCounting(); nav.back() } else leave.armed = true }
    BackHandler { back() }
    // Time is up, or the session was ended on the server: back to the main screen by itself.
    LaunchedEffect(over) { if (over) { repo.endCounting(); nav.home() } }

    var unclear by remember { mutableIntStateOf(0) }
    DisposableEffect(tracker) { onDispose { val id = live.session?.id ?: session.id; kotlin.concurrent.thread { tracker.rest().forEach { repo.unclear(id, it) } } } }

    val here = s.people.count { s.marks[it.id]?.present == true }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val compact = maxWidth > maxHeight && maxHeight < 520.dp
        val sheetMax = maxHeight - 76.dp
        CameraBox(Modifier.fillMaxSize()) { f ->
            try {
                val found = faces.find(f)
                if (counting) {
                    val seen = tracker.update(f, found, match, System.currentTimeMillis())
                    val new = seen.known.count { it.id !in live.marks } + seen.fresh.size
                    repo.counted(seen.known)
                    seen.unclear.forEach { repo.unclear(session.id, it) }
                    val dim = tracker.tracks.count { it.unclear }
                    val ids = seen.known.map { it.id } + seen.fresh.mapNotNull { (t, n) -> repo.unknown(n)?.also { t.person = it }?.id }
                    val view2 = tracker.tracks.map { it.face to it.person?.id }
                    scope.launch {
                        ids.forEach { recent.remove(it); recent.add(0, it) }
                        boxes = (f.w to f.h) to view2; unclear = dim
                        if (new > 0 && repo.sound) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    }
                } else { val v = found.map { it to null }; scope.launch { boxes = (f.w to f.h) to v } }
            } catch (e: Exception) { scope.launch { broken = why(e) } }
        }
        val pen = rememberTextMeasurer()
        Canvas(Modifier.fillMaxSize()) {
            val (dim, list) = boxes
            val k = max(size.width / dim.first, size.height / dim.second)
            val ox = (size.width - dim.first * k) / 2
            val oy = (size.height - dim.second * k) / 2
            for ((face, id) in list) {
                val p = id?.let { repo.current(it) }
                val w = max(face.w, face.h) * k * 1.12f
                val x = (face.x + face.w / 2) * k + ox - w / 2
                val y = (face.y + face.h / 2) * k + oy - w / 2
                val c = if (p == null) Color.White.copy(alpha = 0.55f) else if (p.unknown) Color(0xFFFFB347) else Cyan
                drawRoundRect(c, Offset(x, y), Size(w, w), CornerRadius(min(w / 4, 16.dp.toPx())), Stroke(2.5.dp.toPx(), pathEffect = if (p?.unknown == true) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())) else null))
                if (p != null) {
                    val t = pen.measure(if (p.unknown) short(p.name) else listOf(short(p.name.substringBefore(' ')), s.tag(p)).filter { it.isNotEmpty() }.joinToString(" "), TextStyle(Color(0xFF14141C), 13.sp, FontWeight.SemiBold, fontFamily = Inter), maxLines = 1)
                    val tw = t.size.width + 18.dp.toPx(); val th = 23.dp.toPx()
                    val tx = (x + w / 2 - tw / 2).coerceIn(4.dp.toPx(), max(4.dp.toPx(), size.width - tw - 4.dp.toPx()))
                    drawRoundRect(c, Offset(tx, y - th - 6.dp.toPx()), Size(tw, th), CornerRadius(th / 2))
                    drawText(t, topLeft = Offset(tx + 9.dp.toPx(), y - th - 6.dp.toPx() + (th - t.size.height) / 2))
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xC70A0C12), Color.Transparent))).statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 40.dp)) {
            Small(Glyph.Back, "Stop and go back", Color.White, size = 24.dp) { back() }
            Column(Modifier.align(Alignment.Center).padding(horizontal = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(repo.countingRoom.ifEmpty { session.room.ifEmpty { LocalDate.parse(session.date).long() } }, size = 18.sp, color = Color.White, weight = FontWeight.Bold, lines = 1)
                T("${hm(session.start)} till ${hm(session.end)}" + if (s.counting > 1) ", ${s.counting} phones counting" else "", size = 14.sp, color = Color.White, align = TextAlign.Center)
            }
        }
        Hint("Go back again to stop counting", leave)
        AllSeen(boxes.second.size > 1 && boxes.second.all { it.second != null })
        Column(Modifier.align(if (compact) Alignment.BottomEnd else Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(12.dp).widthIn(max = if (compact) 360.dp else 560.dp).fillMaxWidth()) {
        CheerBanner(repo, recent, Modifier.padding(bottom = 10.dp))
        Column(Modifier.fillMaxWidth().then(if (compact) Modifier.heightIn(max = sheetMax).verticalScroll(rememberScrollState()) else Modifier).clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) { T("$here", size = 50.sp, weight = FontWeight.Bold); T("of ${s.people.size} present", Modifier.padding(start = 8.dp, bottom = 9.dp), color = C.sub) }
                T(when { before -> "Starts at ${hm(session.start)}"; over -> "Session has ended"; minute >= session.end -> "Opened again"; else -> left(session.end - minute) }, Modifier.padding(start = 8.dp, bottom = 10.dp), 14.sp, C.sub)
            }
            Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(C.line))
            val rows = recent.mapNotNull { repo.current(it) }.distinctBy { it.id }.take(2)
            if (rows.isEmpty()) Say(broken ?: if (before) "Counting has not started yet" else "Point the camera at the room", "")
            rows.forEach { p -> val m = s.marks[p.id]; Say(s.called(p), if (m == null) "" else if (!m.present) "Taken off by hand" else if (m.device.isNotEmpty() && m.device != s.link?.phone) "Skipped, counted by ${short(m.device)}" else "Counted at ${clock(m.at)}", dot = if (p.unknown) Orange else if (m?.present == true && (m.device.isEmpty() || m.device == s.link?.phone)) Green else C.off) }
            if (unclear > 0) Say(if (unclear == 1) "1 face not recognised" else "$unclear faces not recognised", "Move closer", dot = Orange)
            if (!s.online) Say("Not connected", if (s.waiting > 0) "${s.waiting} saved, sent later" else "Still counting", C.bad, Orange)
            val u = s.people.count { it.unknown && s.marks[it.id]?.present == true }
            if (u > 0) Row(Modifier.fillMaxWidth().padding(start = 6.dp).height(46.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Dot(Orange); T(if (u == 1) "1 unknown person" else "$u unknown people", Modifier.weight(1f), weight = FontWeight.Medium); Chip("View", label = "View unknown people") { nav.go("people") } }
            if (!before) LateRow(repo, s, nav)
            Pill("Finish", Modifier.padding(top = 8.dp).fillMaxWidth(), glyph = Glyph.Check) { finish() }
        }
        }
    }
}

@Composable
private fun Say(a: String, b: String, color: Color = C.sub, dot: Color? = null) = Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(42.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
    if (dot != null) Dot(dot)
    T(a, Modifier.weight(1f), weight = FontWeight.Medium, lines = 1)
    if (b.isNotEmpty()) T(b, size = 13.sp, color = color, lines = 1)
}

// ---- lists of people ----

/** A name, with the person's number under it when there is one to show. */
@Composable
fun Named(name: String, id: String, modifier: Modifier = Modifier, lines: Int = 1) = Column(modifier) {
    T(name, weight = FontWeight.SemiBold, lines = lines)
    if (id.isNotEmpty()) T(id, size = 13.sp, color = C.sub)
}

/** Opens someone's photo, with a way to their details. */
@Composable
fun PhotoDialog(repo: Repo, p: Person, edit: () -> Unit, close: () -> Unit) {
    val (pic, note) = photoOf(repo, p)
    Dialog(close) {
        Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(C.chip), Alignment.Center) {
                if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else T(note, Modifier.padding(20.dp), 15.sp, C.sub, align = TextAlign.Center)
            }
            T(p.name, Modifier.padding(top = 14.dp), 20.sp, weight = FontWeight.Bold, align = TextAlign.Center, lines = 1)
            T(p.pid, Modifier.padding(bottom = 16.dp), 14.sp, C.sub)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Pill("Close", Modifier.weight(1f), main = false, onClick = close); Pill("Edit", Modifier.weight(1f), onClick = edit) }
        }
    }
}

@Composable
private fun photoOf(repo: Repo, p: Person): Pair<ImageBitmap?, String> {
    var pic by remember(p.id) { mutableStateOf<ImageBitmap?>(null) }
    var note by remember(p.id) { mutableStateOf(if (p.hasPhoto) "Loading" else "No photo") }
    LaunchedEffect(p.id) {
        if (p.hasPhoto) try { val b = repo.photo(p.id); pic = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }; if (pic == null) note = "The photo could not be opened" } catch (e: IOException) { note = why(e) }
    }
    return pic to note
}

@Composable
private fun PersonButtons(p: Person, nav: Nav, photo: (Person) -> Unit) {
    if (p.unknown) Small(Glyph.Edit, "Edit ${p.name}") { nav.go("edit:${p.id}") }
    if (p.hasPhoto) Small(Glyph.Photo, "Photo of ${p.name}") { photo(p) }
}

@Composable
fun PeoplePage(repo: Repo, s: AppState, nav: Nav) {
    var photo by remember { mutableStateOf<Person?>(null) }
    var find by rememberSaveable { mutableStateOf("") }
    val found = s.people.filter { it.finds(find) }
    val groups = listOf("Regular" to found.filter { it.status == "regular" }, "New" to found.filter { it.status == "new" }).filter { it.second.isNotEmpty() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val side = ((maxWidth - 600.dp) / 2).coerceAtLeast(0.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = safe.calculateStartPadding(dir) + 18.dp + side, end = safe.calculateEndPadding(dir) + 18.dp + side, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
            item { Dashed("Add a person") { nav.go("add") } }
            if (s.people.isNotEmpty()) item { Card(Modifier.padding(top = 12.dp)) { Field("Search", find, "Name or ID", KeyboardOptions(autoCorrectEnabled = false)) { find = it } } }
            groups.asReversed().forEach { (title, list) ->
                item(title) { Head(title, Modifier.padding(top = 10.dp)) { T("${list.size}", size = 14.sp, color = C.sub) } }
                val order = list.sortedByDescending { it.unknown }
                itemsIndexed(order, { _, p -> p.id }) { i, p ->
                    Rows(i, order.size) {
                        Row(Modifier.fillMaxWidth().clickable { nav.go("edit:${p.id}") }.defaultMinSize(minHeight = 62.dp).padding(start = 14.dp, end = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                            Thumb(repo, p)
                            Named(p.name, p.pid.ifEmpty { "ID after sync" }, Modifier.weight(1f))
                            Row { PersonButtons(p, nav) { photo = it } }
                        }
                    }
                }
            }
            if (groups.isEmpty()) item { T(if (s.people.isNotEmpty()) "Nobody matches that search." else "Nobody yet. Start counting and new faces are added by themselves.", Modifier.fillMaxWidth().padding(40.dp), 15.sp, C.sub, align = TextAlign.Center) }
        }
        TitleBar("People", nav::back)
    }
    photo?.let { p -> PhotoDialog(repo, p, { photo = null; nav.go("edit:${p.id}") }) { photo = null } }
}

@Composable
fun ResultPage(repo: Repo, s: AppState, nav: Nav) {
    val x = s.session ?: run { LaunchedEffect(Unit) { nav.home() }; return }
    var photo by remember { mutableStateOf<Person?>(null) }
    val here = s.people.count { s.marks[it.id]?.present == true }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(s.unsent && !s.online) {
        if (s.unsent && !s.online && Build.VERSION.SDK_INT >= 33 && !repo.askedNotice) { repo.askedNotice = true; allow.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val side = ((maxWidth - 600.dp) / 2).coerceAtLeast(0.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = safe.calculateStartPadding(dir) + 18.dp + side, end = safe.calculateEndPadding(dir) + 18.dp + side, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp)) {
            item {
                Card {
                    Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Tile(Glyph.People, size = 58.dp)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.Bottom) { T("$here", size = 44.sp, weight = FontWeight.Bold); T("of ${s.people.size} present", Modifier.padding(start = 8.dp, bottom = 9.dp), color = C.sub) }
                            T("${hm(x.start)} till ${hm(x.end)}" + if (x.room.isNotEmpty()) ", ${x.room}" else "", size = 14.sp, color = C.sub, lines = 1)
                        }
                    }
                    LateRow(repo, s, nav, 16.dp)
                    if (s.waiting > 0) T("${s.waiting} not sent yet. They are sent once the PC is reachable.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), 14.sp, C.bad)
                    if (s.reviews > 0) T(if (s.reviews == 1) "1 face to review on the PC, under People" else "${s.reviews} faces to review on the PC, under People", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), 14.sp, C.sub)
                }
            }
            item { Column(Modifier.padding(top = 10.dp, bottom = 8.dp)) { Head("Who was here"); T("Tap a name to correct it", Modifier.padding(horizontal = 4.dp), 14.sp, C.sub) } }
            val order = s.people.sortedByDescending { it.unknown }
            itemsIndexed(order, { _, p -> p.id }) { i, p ->
                Rows(i, order.size) {
                    val m = s.marks[p.id]?.takeIf { it.present }
                    Row(Modifier.fillMaxWidth().clickable { repo.correct(p.id, m == null) }.defaultMinSize(minHeight = 58.dp).padding(start = 16.dp, end = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Dot(if (m == null) C.off else Green)
                        Named(p.name, s.tag(p), Modifier.weight(1f))
                        T(if (m == null) "Not seen" else if (m.manual) "By hand" else clock(m.at), size = 14.sp, color = if (m == null) C.bad else C.sub, weight = FontWeight.Medium)
                        Row { PersonButtons(p, nav) { photo = it } }
                    }
                }
            }
        }
        TitleBar(LocalDate.parse(x.date).long(), nav::back)
    }
    photo?.let { p -> PhotoDialog(repo, p, { photo = null; nav.go("edit:${p.id}") }) { photo = null } }
}

// ---- details ----

@Composable
private fun Details(name: String, setName: (String) -> Unit, birthday: String, setBirthday: (String) -> Unit, gender: String, note: String?, setGender: (String) -> Unit, hint: String = "Type a name", under: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    Card {
        Field("Name", name, hint, KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false)) { setName(it.take(80)) }
        under()
        Line()
        Item("Birthday", Modifier.clickable {
            val d = runCatching { LocalDate.parse(birthday) }.getOrDefault(LocalDate.of(2000, 1, 1))
            DatePickerDialog(context, { _, y, m, dd -> setBirthday(LocalDate.of(y, m + 1, dd).toString()) }, d.year, d.monthValue - 1, d.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
        }) { T(runCatching { LocalDate.parse(birthday).short() }.getOrDefault("Not set"), color = C.blue, weight = FontWeight.SemiBold) }
        Line()
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 76.dp).padding(start = 16.dp, end = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("Gender"); if (note != null) T(note, size = 13.sp, color = C.sub) }
            Segments(listOf("Male", "Female"), when (gender) { "male" -> 0; "female" -> 1; else -> -1 }) { setGender(if (it == 0) "male" else "female") }
        }
    }
}

@Composable
fun EditPage(repo: Repo, s: AppState, id: String, nav: Nav) {
    val p = repo.current(id) ?: run { LaunchedEffect(Unit) { nav.back() }; return }
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(if (p.unknown) "" else p.name) }
    var birthday by rememberSaveable { mutableStateOf(p.birthday) }
    var gender by rememberSaveable { mutableStateOf(p.gender) }
    var touched by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var same by remember { mutableStateOf<List<Person>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Person?>(null) }
    val order = remember(s.people, p.id) { alike(p, s.people) }
    val (pic, text) = photoOf(repo, p)
    fun save(asIs: Boolean) {
        busy = true
        scope.launch { try { repo.edit(p.id, name, birthday, gender, asIs); nav.back() } catch (e: SameName) { same = e.others } catch (e: IOException) { note = why(e) } finally { busy = false } }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(top = PageTop + 4.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(216.dp).clip(RoundedCornerShape(40.dp)).background(C.card).then(if (p.unknown) Modifier.border(3.dp, Orange, RoundedCornerShape(40.dp)) else Modifier), Alignment.Center) { if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else T(text, Modifier.padding(16.dp), 15.sp, C.sub, align = TextAlign.Center) }
            T(if (p.unknown) "Who is this?" else p.name, Modifier.padding(top = 14.dp), 21.sp, weight = FontWeight.Bold, align = TextAlign.Center, lines = 1)
            T(if (p.num == 0L) "ID after sync" else p.pid + if (p.was.isEmpty()) "" else ", also had " + p.was.joinToString { showNumber(it) }, Modifier.padding(bottom = 4.dp), 14.sp, C.sub, align = TextAlign.Center)
            Row(Modifier.padding(top = 2.dp, bottom = 20.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Dot(if (p.status == "new") Orange else Green); T(if (p.status == "new") "On the New page of the sheet" else "On the Regular page of the sheet", size = 14.sp, color = C.sub) }
            if (p.unknown && s.people.any { !it.unknown }) Card(Modifier.padding(bottom = 14.dp)) { Feature(Glyph.People, "Already registered?", "Pick who it is from the photos", Modifier.clickable { nav.go("same:${p.id}") }) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) } }
            Details(name, { name = it }, birthday, { birthday = it }, gender, if (p.unknown && !touched && gender != "") "Guessed from photo" else null, { gender = it; touched = true }, p.name) {
                if (p.unknown && name.isNotBlank()) Suggestions(repo, order.filter { it.finds(name) }, name.trim()) { pick = it }
            }
            }
        }
        TitleBar(if (p.unknown) p.name else "Edit person", nav::back)
        Floating { Pill(if (busy) "Saving" else "Save", Modifier.weight(1f), enabled = name.isNotBlank() && !busy, glyph = Glyph.Check) { save(false) } }
    }
    same?.let { others ->
        Dialog({ same = null }) {
            Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(22.dp), Arrangement.spacedBy(10.dp)) {
                T("${short(others[0].name)} already exists", size = 20.sp, weight = FontWeight.Bold)
                T("If this is the same person, both entries and their attendance are joined. That cannot be undone.", Modifier.padding(bottom = 8.dp), 15.sp, C.sub)
                others.forEach { o ->
                    val born = runCatching { ", born " + LocalDate.parse(o.birthday).short() }.getOrDefault("")
                    if (o.pid.isNotEmpty()) T(o.pid + born, size = 14.sp, color = C.sub)
                    Pill("Same person, join them", Modifier.fillMaxWidth()) { same = null; busy = true; scope.launch { try { repo.merge(o.id, p.id); nav.back() } catch (e: IOException) { note = why(e) } finally { busy = false } } }
                }
                Pill("Different person", Modifier.fillMaxWidth(), main = false) { same = null; save(true) }
            }
        }
    }
    pick?.let { o -> SameAsk(repo, s, p, o, { pick = null }) { pick = null; busy = true; scope.launch { try { repo.merge(o.id, p.id); nav.back() } catch (e: IOException) { note = why(e) } finally { busy = false } } } }
    Notice(note) { note = null }
}

/** The registered people whose name or ID holds what was typed, with their photos. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Suggestions(repo: Repo, list: List<Person>, typed: String, pick: (Person) -> Unit) {
    if (list.isEmpty()) return
    // The keyboard is up while this shows, so the page moves to keep the names in sight.
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(list.map { it.id }) { view.bringIntoView() }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(view).padding(horizontal = 10.dp).padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, C.line, RoundedCornerShape(20.dp)).padding(6.dp)) {
        list.take(SUGGESTED).forEach { o ->
            key(o.id) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { pick(o) }.semantics(mergeDescendants = true) {}.padding(7.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Portrait(repo, o, Modifier.size(48.dp), 14.dp)
                    Column(Modifier.weight(1f)) {
                        Text(marked(o.name, typed, C.blue), color = C.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val born = runCatching { "born " + LocalDate.parse(o.birthday).short() }.getOrNull()
                        T(listOfNotNull(o.pid.ifEmpty { null }, born).joinToString(" · "), size = 13.sp, color = C.sub)
                    }
                }
            }
        }
        if (list.size > SUGGESTED) T("${list.size - SUGGESTED} more. Keep typing.", Modifier.padding(7.dp), 13.sp, C.sub)
    }
}

private const val SUGGESTED = 5

/** [name] with the typed part picked out. */
private fun marked(name: String, typed: String, color: Color) = buildAnnotatedString {
    append(name)
    val i = name.indexOf(typed, ignoreCase = true)
    if (i >= 0) addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), i, i + typed.length)
}

/** Shows both faces and asks, because joining cannot be undone. */
@Composable
private fun SameAsk(repo: Repo, s: AppState, p: Person, o: Person, no: () -> Unit, yes: () -> Unit) {
    Dialog(no) {
        Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(22.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                listOf(p, o).forEach { x -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Portrait(repo, x, Modifier.fillMaxWidth().aspectRatio(1f)); T(x.name, Modifier.padding(top = 7.dp), 14.sp, C.sub, align = TextAlign.Center, lines = 1); T(x.pid, size = 12.sp, color = C.sub) } }
            }
            T("Is this ${short(s.called(o))}?", Modifier.padding(top = 4.dp), 20.sp, weight = FontWeight.Bold)
            T("${short(p.name)} and their attendance move to ${short(s.called(o))}, and the app learns this look. ${short(s.called(o))} keeps their own name, birthday, gender and ID. That cannot be undone.", Modifier.padding(bottom = 8.dp), 15.sp, C.sub)
            Pill("Yes, same person", Modifier.fillMaxWidth(), onClick = yes)
            Pill("No", Modifier.fillMaxWidth(), main = false, onClick = no)
        }
    }
}

/** Everyone registered, most alike first, to say who an Unknown person is. */
@Composable
fun SamePage(repo: Repo, s: AppState, id: String, nav: Nav) {
    val p = repo.current(id) ?: run { LaunchedEffect(Unit) { nav.back() }; return }
    val scope = rememberCoroutineScope()
    var find by rememberSaveable { mutableStateOf("") }
    var pick by remember { mutableStateOf<Person?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val order = remember(s.people, p.id) { alike(p, s.people) }
    val list = order.filter { it.finds(find) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val side = ((maxWidth - 600.dp) / 2).coerceAtLeast(0.dp)
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = safe.calculateStartPadding(dir) + 18.dp + side, end = safe.calculateEndPadding(dir) + 18.dp + side, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop + 4.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Portrait(repo, p, Modifier.size(132.dp))
                    T("Who is this?", Modifier.padding(top = 12.dp), 21.sp, weight = FontWeight.Bold)
                    T("Not sure? Go back and they stay ${short(p.name)}.", Modifier.padding(top = 2.dp, bottom = 16.dp), 14.sp, C.sub, align = TextAlign.Center)
                    Card { Field("Search", find, "Name or ID", KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false)) { find = it } }
                    T(if (list.isEmpty()) "Nobody by that name or ID" else "Most alike first", Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp), 14.sp, C.sub)
                }
            }
            items(list, { it.id }) { o ->
                Column(Modifier.clip(RoundedCornerShape(22.dp)).clickable(enabled = !busy) { pick = o }.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Portrait(repo, o, Modifier.fillMaxWidth().aspectRatio(1f))
                    T(o.name, Modifier.padding(start = 4.dp, end = 4.dp, top = 7.dp), 14.sp, weight = FontWeight.SemiBold, align = TextAlign.Center, lines = 1)
                    T(o.pid, size = 12.sp, color = C.sub)
                }
            }
        }
        TitleBar(p.name, nav::back)
    }
    pick?.let { o ->
        SameAsk(repo, s, p, o, { pick = null }) {
            pick = null; busy = true
            scope.launch { try { repo.merge(o.id, p.id); nav.back(); nav.back() } catch (e: IOException) { note = why(e) } finally { busy = false } }
        }
    }
    Notice(note) { note = null }
}

/** Registered people, the ones who look most like [p] first. */
fun alike(p: Person, people: List<Person>): List<Person> =
    people.filter { !it.unknown && it.id != p.id }.map { o -> o to (p.faces.maxOfOrNull { a -> o.faces.maxOfOrNull { Faces.same(a, it) } ?: -1f } ?: -1f) }
        .sortedWith(compareBy({ -it.second }, { it.first.name.lowercase() })).map { it.first }

/** Small pictures already made, so a list does not decode them again while it scrolls. */
private val thumbs = LruCache<String, ImageBitmap>(300)

/** Someone in a list: their saved photo, or their initials until it is here or when there is none. */
@Composable
fun Thumb(repo: Repo, p: Person) {
    var pic by remember(p.id) { mutableStateOf(thumbs[p.id]) }
    LaunchedEffect(p.id, p.hasPhoto) {
        if (pic == null && p.hasPhoto) pic = try {
            val bytes = repo.photo(p.id)
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 3 })?.asImageBitmap() }?.also { thumbs.put(p.id, it) }
        } catch (e: IOException) { null }
    }
    val shape = RoundedCornerShape(13.dp)
    pic?.let { Image(it, null, Modifier.size(42.dp).clip(shape).then(if (p.unknown) Modifier.border(2.dp, Orange, shape) else Modifier), contentScale = ContentScale.Crop) } ?: Initials(p)
}

/** Someone's photo in a rounded square, or their initials without one. */
@Composable
private fun Portrait(repo: Repo, p: Person, modifier: Modifier, corner: Dp = 22.dp) {
    val (pic, _) = photoOf(repo, p)
    Box(modifier.clip(RoundedCornerShape(corner)).background(C.chip).then(if (p.unknown) Modifier.border(3.dp, Orange, RoundedCornerShape(corner)) else Modifier), Alignment.Center) {
        if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Initials(p)
    }
}

/** One look at one face from the front. It takes itself once the face is steady, so nobody has to pose. */
class Capture(private val faces: Faces) {
    @Volatile var look: FloatArray? = null
        private set
    var photo: ByteArray? = null
        private set
    var male = 0.5f
        private set
    private var steady = 0

    /** Takes one picture in and returns what to tell the person. */
    fun add(f: Frame): String {
        if (look != null) return ask()
        val face = faces.find(f).maxByOrNull { it.w } ?: run { steady = 0; return "Point the camera at one face" }
        if (face.w < f.w * 0.16f) { steady = 0; return "Move closer" }
        if (face.turn !in -0.2f..0.2f) { steady = 0; return ask() }
        if (++steady < 2) return "Hold still"
        photo = faces.photo(f, face); male = faces.male(f, face); look = faces.describe(f, face)
        return ask()
    }

    fun ask() = if (look == null) "Look at the camera" else "Photo taken"
}

@Composable
fun AddPage(repo: Repo, faces: Faces, nav: Nav) {
    val scope = rememberCoroutineScope()
    var cap by remember { mutableStateOf(Capture(faces)) }
    var done by remember { mutableStateOf(false) }
    var say by remember { mutableStateOf(cap.ask()) }
    val id = rememberSaveable { Repo.newId() }
    var name by rememberSaveable { mutableStateOf("") }
    var birthday by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf("") }
    var touched by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var dup by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun save(force: Boolean) {
        busy = true
        scope.launch {
            try { repo.register(id, name, birthday, gender, listOf(cap.look!!), cap.photo!!, force); nav.back() } catch (e: ServerError) { if (e.code == 409) dup = e.body.optString("name") else note = why(e) } catch (e: IOException) { note = why(e) } finally { busy = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(top = PageTop + 4.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(252.dp), Alignment.Center) {
                Box(Modifier.size(220.dp).clip(CircleShape).background(C.chip)) {
                    val shot = remember(done) { cap.photo?.takeIf { done }?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                    if (shot != null) Image(shot, "Photo just taken", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else CameraBox(Modifier.fillMaxSize()) { f ->
                        val c = cap
                        if (c.look == null) { val m = try { c.add(f) } catch (e: CancellationException) { throw e } catch (e: Exception) { why(e) }
                            scope.launch { say = m; done = c.look != null; if (!touched && done) gender = if (c.male >= 0.5f) "male" else "female" } }
                    }
                }
                val line = C.quiet
                Canvas(Modifier.fillMaxSize()) {
                    val w = 7.dp.toPx(); val o = Offset(w / 2, w / 2); val z = Size(size.width - w, size.height - w)
                    drawArc(line, 0f, 360f, false, o, z, style = Stroke(w))
                    if (done) drawArc(BlueFill, -90f, 360f, false, o, z, style = Stroke(w, cap = StrokeCap.Round))
                }
            }
            T(say, Modifier.padding(top = 16.dp), 21.sp, weight = FontWeight.Bold, align = TextAlign.Center)
            if (!done) T("One photo is enough", Modifier.padding(top = 2.dp, bottom = 20.dp), 14.sp, C.sub)
            else Box(Modifier.padding(bottom = 8.dp)) { Chip("Take again", label = "Take the photo again") { cap = Capture(faces); done = false; say = cap.ask() } }
            Details(name, { name = it }, birthday, { birthday = it }, gender, if (touched) null else if (gender.isEmpty()) "Filled in from the photo" else "Guessed from photo", { gender = it; touched = true })
            }
        }
        TitleBar("Add a person", nav::back)
        Floating { Pill(if (busy) "Saving" else "Save", Modifier.weight(1f), enabled = done && name.isNotBlank() && !busy, glyph = Glyph.Check) { save(false) } }
    }
    dup?.let { Ask("Already registered?", "This face looks like ${short(it)}.", "Add anyway", "Cancel", { dup = null }) { dup = null; save(true) } }
    Notice(note) { note = null }
}

// ---- sharing the debug log ----

private suspend fun share(context: Context, name: String, b: ByteArray, type: String) {
    val u = withContext(Dispatchers.IO) { val f = File(context.cacheDir, "sheets").apply { deleteRecursively(); mkdirs() }.resolve(name); f.writeBytes(b); FileProvider.getUriForFile(context, "${context.packageName}.files", f) }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}
