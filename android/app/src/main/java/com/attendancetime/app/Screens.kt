package com.attendancetime.app

import android.net.Uri
import android.content.ActivityNotFoundException
import android.Manifest
import android.app.DatePickerDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

// ---- moving between pages ----

class Nav(val pages: SnapshotStateList<String>) {
    fun go(p: String) { if (pages.last() != p) pages += p }
    fun back() { if (pages.size > 1) pages.removeAt(pages.lastIndex) }
    fun swap(p: String) { pages[pages.lastIndex] = p }
    fun home() { while (pages.size > 1) pages.removeAt(pages.lastIndex) }
}

@Composable
fun Root(repo: Repo, faces: Faces, start: String = "home") {
    val s by repo.state.collectAsStateWithLifecycle()
    val x by repo.extra.state.collectAsStateWithLifecycle()
    val nav = Nav(rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf(start) })
    val page = nav.pages.last()
    BackHandler(nav.pages.size > 1) { nav.back() }
    val exit = rememberTwice()
    BackHandler(nav.pages.size == 1 && !exit.armed) { exit.armed = true }
    if (s.link == null || page != "home") LightBars(s.link != null && (page == "scan" || page == "roll" && x.roll?.ended == 0L))
    LaunchedEffect(s.link == null) { if (s.loaded && s.link == null) nav.home() }
    // In a wide window the pages stay a readable column in the middle. The camera takes it all.
    val camera = s.link != null && (page == "scan" || page == "roll" && x.roll?.ended == 0L)
    Box(Modifier.fillMaxSize().background(C.bg), Alignment.TopCenter) {
        Box(if (camera) Modifier.fillMaxSize() else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).widthIn(max = PageWidth).fillMaxSize()) {
        when {
            !s.loaded -> {}
            s.link == null -> PairPage(repo, null)
            page == "scan" -> ScanPage(repo, faces, s, nav)
            page == "result" -> ResultPage(repo, s, nav)
            page == "roll" -> RollPage(repo, faces, s, nav)
            page == "moments" -> MomentsPage(repo, s, nav)
            page == "people" -> PeoplePage(repo, s, nav)
            page == "add" -> AddPage(repo, faces, nav)
            page == "export" -> ExportPage(repo, nav)
            page == "server" -> ServerPage(repo, s, nav)
            page.startsWith("same:") -> SamePage(repo, s, page.drop(5), nav)
            page.startsWith("edit:") -> EditPage(repo, s, page.drop(5), nav)
            else -> HomePage(repo, s, nav)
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
    if (twice.armed) T(text, Modifier.align(at).navigationBarsPadding().padding(bottom = 28.dp).clip(CircleShape).background(Color(0xFF262A3A)).padding(horizontal = 22.dp, vertical = 13.dp).semantics { liveRegion = LiveRegionMode.Assertive }, 16.sp, Color.White, FontWeight.SemiBold)
}

/** White status bar icons over the dark logo and the camera. The home page asks for them itself as it scrolls. */
@Composable
private fun LightBars(always: Boolean) {
    val view = LocalView.current
    val dark = C.dark
    SideEffect { (view.context as? android.app.Activity)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !always && !dark } }
}

private fun why(e: Throwable) = e.message ?: "Something went wrong"

@Composable
private fun Notice(text: String?, done: () -> Unit) { if (text != null) Ask("Attendance Time", text, "OK", null, done, done) }

// ---- home ----

@Composable
fun HomePage(repo: Repo, s: AppState, nav: Nav) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var clock by remember { mutableLongStateOf(repo.now()) }
    LaunchedEffect(Unit) { while (true) { clock = repo.now(); delay(5000) } }
    val (today, minute) = dayAndMinute(clock)
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    var from by rememberSaveable { mutableIntStateOf(repo.hours.first) }
    var till by rememberSaveable { mutableIntStateOf(repo.hours.second) }
    var room by rememberSaveable { mutableStateOf(repo.room) }
    var open by rememberSaveable { mutableStateOf("") }
    var change by rememberSaveable { mutableStateOf(false) }
    var stop by remember { mutableStateOf(repo.stopAtEnd) }
    var sound by remember { mutableStateOf(repo.sound) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val day = LocalDate.parse(date)
    val problem = when {
        day != today -> if (day < today) "Date has passed" else "Not today"
        minute >= till -> "End time has passed"
        else -> null
    }
    // How far the logo has gone, from 0 to 1. Read while drawing, so scrolling does not rebuild the page.
    val density = LocalDensity.current
    val gone = { with(density) { (scroll.value / 270.dp.toPx()).coerceIn(0f, 1f) } }
    val title = { ((gone() - 0.7f) / 0.3f).coerceIn(0f, 1f) }
    val small by remember { derivedStateOf { gone() > 0.6f } }
    LightBars(!small)

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = maxWidth
            // In a low window the logo is smaller, so what is under it still shows.
            val logo = min(width, maxHeight * 0.6f / 1.025f)
            // Tall status bars push the logo down so its name stays clear of them.
            val drop = (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - 34.dp).coerceAtLeast(0.dp)
            val hero = logo * 1.025f + drop
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(hero - 8.dp)) {
                    // The logo sinks and fades as the page scrolls up over it.
                    Box(Modifier.fillMaxWidth().requiredHeight(hero).align(Alignment.TopCenter).graphicsLayer {
                        val p = gone()
                        alpha = 1 - p; translationY = min(scroll.value.toFloat(), 330.dp.toPx()) * 0.45f; scaleX = 1 - p * 0.08f; scaleY = scaleX
                        compositingStrategy = CompositingStrategy.Offscreen
                    }.drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0f to Color.Black, 0.74f to Color.Black, 0.81f to Color.Black.copy(alpha = 0.85f), 0.9f to Color.Black.copy(alpha = 0.5f), 0.96f to Color.Black.copy(alpha = 0.15f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    }.clipToBounds().background(Color.Black)) {
                        Image(painterResource(R.drawable.logo), "Attendance Time", Modifier.fillMaxWidth().wrapContentSize(Alignment.TopCenter, unbounded = true).offset(y = drop - 8.dp).size(logo * 1.092f), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 28.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
                    T("Everyone in the room, counted once", Modifier.fillMaxWidth(), 14.sp, C.sub, align = TextAlign.Center)
                    Pill(problem ?: if (busy) "Starting" else "Start counting", Modifier.fillMaxWidth(), enabled = problem == null && !busy, glyph = Glyph.Camera) {
                        focus.clearFocus(); busy = true; repo.room = room.trim(); repo.hours = from to till
                        scope.launch {
                            try { repo.begin(date, from, till, room.trim()); nav.go("scan") } catch (e: IOException) { note = why(e) } finally { busy = false }
                        }
                    }
                    Column {
                        val flip = { focus.clearFocus(); open = ""; change = !change }
                        Head("Session") { Chip(if (change) "Done" else "Change", if (change) Glyph.Check else Glyph.Edit, if (change) "Close the session details" else "Change the session", flip) }
                        Card {
                            Feature(Glyph.Calendar, room.trim().ifEmpty { "No room name" }, day.long(), Modifier.clickable(onClick = flip), "${hm(from)} till ${hm(till)}") { Draw(if (change) Glyph.Down else Glyph.Next, 20.dp, C.sub, 2.1f) }
                            if (change) {
                                Line()
                                Item("Date", Modifier.clickable { focus.clearFocus(); open = if (open == "date") "" else "date" }) { T(day.long(), color = C.blue, weight = FontWeight.SemiBold) }
                                if (open == "date") Month(day) { date = it.toString(); open = "" }
                                Line()
                                Item("Time") {
                                    Row(Modifier.offset(x = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TimeChip(hm(from), "Start time", open == "from") { focus.clearFocus(); open = if (open == "from") "" else "from" }
                                        T("till", size = 14.sp, color = C.sub)
                                        TimeChip(hm(till), "End time", open == "till") { focus.clearFocus(); open = if (open == "till") "" else "till" }
                                    }
                                }
                                if (open == "from") Wheels(from) { from = it.coerceAtMost(1425); if (till <= from) till = min(1439, from + 60) }
                                if (open == "till") Wheels(till) { if (it > from) till = it }
                                Line()
                                Field("Room", room, "No name", KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)) { room = it.take(60) }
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
                            Toggle(Glyph.Clock, "Stop at end time", "Closes the count at ${hm(till)}", stop) { stop = it; repo.stopAtEnd = it }
                            Line()
                            Toggle(Glyph.Sound, "Sound when counted", "Beep for each new person", sound) { sound = it; repo.sound = it }
                        }
                    }
                    Column {
                        Head("Server")
                        Card {
                            Feature(Glyph.Computer, s.link?.server ?: "", if (s.online) "Connected" else "Not connected", Modifier.clickable { nav.go("server") }, s.link?.host, if (s.online) Green else Orange) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) }
                        }
                    }
                    Column {
                        Head("Records")
                        Card {
                            s.sessions.take(8).forEach { x ->
                                Item(LocalDate.parse(x.date).long(), Modifier.clickable { repo.show(x); nav.go("result") }, "${hm(x.start)} till ${hm(x.end)}") { T("${x.count} present", size = 14.sp, color = C.sub) }
                                Line()
                            }
                            LinkRow("Export to Excel") { nav.go("export") }
                        }
                    }
                    val context = LocalContext.current
                    Column {
                        Head("Support")
                        SupportCard { url -> try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: ActivityNotFoundException) { note = "No app here can open $url" } }
                    }
                    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
                    T("Made by Crescendo" + if (version != null) " \u00B7 v$version" else "", Modifier.fillMaxWidth().padding(top = 8.dp), 13.sp, C.sub, align = TextAlign.Center)
                }
            }
        }
        // The logo becomes this small title.
        val bg = C.bg; val line = C.line
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(bg, alpha = title()); if (title() > 0.9f) drawRect(line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 4.dp).height(48.dp)) {
                Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = title() }.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    T("Attendance", size = 20.sp, weight = FontWeight.Bold); Cup(); T("Time", size = 20.sp, weight = FontWeight.Bold)
                }
            }
        }
    }
    Notice(note) { note = null }
}

/** The maker's donation links, on white chips so the logos read in light and dark. */
@Composable
private fun SupportCard(open: (String) -> Unit) = Card {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Image(painterResource(R.drawable.sticker), null, Modifier.size(52.dp))
            Column(Modifier.weight(1f)) {
                T("Free to use", size = 17.sp, weight = FontWeight.SemiBold)
                T("If it saves you a roll call by hand, buy me a coffee. Thank you!", size = 14.sp, color = C.sub)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("Ko-fi", R.drawable.logo_kofi, "https://ko-fi.com/coffeetime_with_crescendo"),
                Triple("PayPal", R.drawable.logo_paypal, "https://paypal.me/CrescendoCoffeeTime"),
                Triple("Reddit", R.drawable.logo_reddit, "https://www.reddit.com/r/CrescendoTime/"),
            ).forEach { (name, logo, url) ->
                val shape = RoundedCornerShape(20.dp)
                Box(Modifier.weight(1f).height(60.dp).clip(shape).background(Color.White).border(1.dp, Color(0xFFD5DBE4), shape).clickable(role = Role.Button) { open(url) }.padding(14.dp), Alignment.Center) {
                    Image(painterResource(logo), name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

@Composable
private fun TimeChip(text: String, label: String, on: Boolean, click: () -> Unit) =
    Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) C.soft else Color.Transparent).clickable(onClick = click).semantics { contentDescription = "$label $text" }.padding(horizontal = 10.dp), Alignment.Center) { T(text, color = C.blue, weight = FontWeight.SemiBold) }

@Composable
private fun Month(day: LocalDate, pick: (LocalDate) -> Unit) {
    var m by remember { mutableStateOf(YearMonth.from(day)) }
    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Small(Glyph.Back, "Previous month") { m = m.minusMonths(1) }
            T(m.title(), size = 16.sp, weight = FontWeight.SemiBold)
            Small(Glyph.Next, "Next month") { m = m.plusMonths(1) }
        }
        Row { "SMTWTFS".forEach { T(it.toString(), Modifier.weight(1f), 13.sp, C.sub, align = TextAlign.Center) } }
        val lead = m.atDay(1).dayOfWeek.value % 7
        for (w in 0 until (lead + m.lengthOfMonth() + 6) / 7) Row {
            for (i in 0 until 7) {
                val d = w * 7 + i - lead + 1
                Box(Modifier.weight(1f).height(44.dp), Alignment.Center) {
                    if (d in 1..m.lengthOfMonth()) {
                        val on = m.atDay(d) == day
                        Box(Modifier.size(42.dp).clip(CircleShape).background(if (on) Blue else Color.Transparent).clickable { pick(m.atDay(d)) }, Alignment.Center) { T("$d", size = 16.sp, color = if (on) Color.White else C.text, weight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Wheels(v: Int, set: (Int) -> Unit) = Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.Center, Alignment.CenterVertically) {
    Wheel(v / 60, 24, "Hour", { "$it" }) { set(it * 60 + v % 60) }
    T(":", Modifier.padding(horizontal = 16.dp), 28.sp, weight = FontWeight.SemiBold)
    Wheel(v % 60, 60, "Minute", { "%02d".format(it) }) { set(v / 60 * 60 + it) }
}

/** A wheel to flick or drag that goes round without end. It reports where it comes to rest; tapping a number turns to it. */
@Composable
private fun Wheel(value: Int, count: Int, label: String, text: (Int) -> String, pick: (Int) -> Unit) {
    val row = 44.dp
    val half = with(LocalDensity.current) { row.toPx() / 2 }
    // The first row on screen is the one above the chosen one.
    val list = rememberLazyListState(count * 500 + value - 1)
    val middle by remember(list, half) { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > half) 2 else 1 } }
    val picked by rememberUpdatedState(pick)
    var rests by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.drop(1).filter { !it }.collect { picked(middle % count); rests++ } }
    // Turns back when the number it rests on was refused, and follows changes made elsewhere.
    LaunchedEffect(value, rests) { if (!list.isScrollInProgress && middle % count != value) list.scrollToItem(middle - middle % count + value - 1) }
    LazyColumn(Modifier.width(84.dp).height(row * 3).semantics { contentDescription = "$label ${text(value)}" }, list, flingBehavior = rememberSnapFlingBehavior(list)) {
        items(count * 1000) { i ->
            val on = i == middle
            Box(Modifier.fillMaxWidth().height(row).clip(CircleShape).clickable { scope.launch { list.animateScrollToItem(i - 1) } }, Alignment.Center) { T(text(i % count), size = if (on) 28.sp else 20.sp, color = if (on) C.text else C.sub, weight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().padding(horizontal = 18.dp).padding(top = PageTop, bottom = 130.dp)) {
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(top = PageTop, start = 18.dp, end = 18.dp, bottom = 130.dp), Arrangement.spacedBy(12.dp)) {
            Card { Feature(Glyph.Computer, s.link?.server ?: "", if (s.online) "Connected" else "Not connected", dot = if (s.online) Green else Orange) }
            Card {
                Item("Address") { T(s.link?.host ?: "", size = 15.sp, color = C.sub) }; Line()
                Item("This phone") { T(s.link?.phone ?: "", size = 15.sp, color = C.sub) }
            }
            Card {
                Toggle(Glyph.Edit, "Debug logging", "Only needed when looking for a problem", debug) { debug = it; repo.debug = it }
                if (debug) { Line(); LinkRow("Share log") { scope.launch { share(context, "attendance-debug.txt", repo.debugText(), "text/plain") } } }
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
    val before = today.toString() == session.date && minute < session.start
    val after = today.toString() != session.date || minute >= session.end
    val counting by rememberUpdatedState(!before && !(after && repo.stopAtEnd) && !session.closed)
    fun finish() { repo.endCounting(); nav.swap("result") }
    val leave = rememberTwice()
    fun back() { if (leave.armed) { repo.endCounting(); nav.back() } else leave.armed = true }
    BackHandler { back() }
    LaunchedEffect(after && repo.stopAtEnd || session.closed) { if (after && repo.stopAtEnd || session.closed) finish() }

    var unclear by remember { mutableIntStateOf(0) }
    DisposableEffect(tracker) { onDispose { val id = live.session?.id ?: session.id; kotlin.concurrent.thread { tracker.rest().forEach { repo.unclear(id, it) } } } }

    val here = s.people.count { s.marks[it.id]?.present == true }
    CameraPage { picture, panel ->
        CameraBox(picture) { f ->
            try {
                val found = faces.find(f)
                if (counting) {
                    val seen = tracker.update(f, found, match, System.currentTimeMillis())
                    val new = seen.known.count { it.id !in live.marks } + seen.fresh.size
                    repo.counted(seen.known)
                    seen.unclear.forEach { repo.unclear(session.id, it) }
                    val dim = tracker.tracks.count { it.unclear }
                    val ids = seen.known.map { it.id } + seen.fresh.map { (t, n) -> repo.unknown(n).also { t.person = it }.id }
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
        Canvas(picture.clipToBounds()) {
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
                    val t = pen.measure(if (p.unknown) p.name else listOf(p.name.substringBefore(' '), s.tag(p)).filter { it.isNotEmpty() }.joinToString(" "), TextStyle(Color(0xFF14141C), 13.sp, FontWeight.SemiBold, fontFamily = Inter), maxLines = 1)
                    val tw = t.size.width + 18.dp.toPx(); val th = 23.dp.toPx()
                    val tx = (x + w / 2 - tw / 2).coerceIn(4.dp.toPx(), max(4.dp.toPx(), size.width - tw - 4.dp.toPx()))
                    drawRoundRect(c, Offset(tx, y - th - 6.dp.toPx()), Size(tw, th), CornerRadius(th / 2))
                    drawText(t, topLeft = Offset(tx + 9.dp.toPx(), y - th - 6.dp.toPx() + (th - t.size.height) / 2))
                }
            }
        }
        Box(picture) { Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xC70A0C12), Color.Transparent))).statusBarsPadding().padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 40.dp)) {
            Small(Glyph.Back, "Stop and go back", Color.White, size = 24.dp) { back() }
            Column(Modifier.align(Alignment.Center).padding(horizontal = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(session.room.ifEmpty { LocalDate.parse(session.date).long() }, size = 18.sp, color = Color.White, weight = FontWeight.Bold, lines = 1)
                T("${hm(session.start)} till ${hm(session.end)}" + if (s.counting > 1) ", ${s.counting} phones counting" else "", size = 14.sp, color = Color.White, align = TextAlign.Center)
            }
        } }
        Hint("Go back again to stop counting", leave)
        Box(picture) { AllSeen(boxes.second.size > 1 && boxes.second.all { it.second != null }) }
        Column(panel, Arrangement.Center) {
        CheerBanner(repo, recent, Modifier.padding(bottom = 10.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) { T("$here", size = 50.sp, weight = FontWeight.Bold); T("of ${s.people.size} present", Modifier.padding(start = 8.dp, bottom = 9.dp), color = C.sub) }
                T(when { before -> "Starts at ${hm(session.start)}"; after -> "Past end time"; else -> left(session.end - minute) }, Modifier.padding(start = 8.dp, bottom = 10.dp), 14.sp, C.sub)
            }
            Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(C.line))
            val rows = recent.mapNotNull { repo.current(it) }.distinctBy { it.id }.take(2)
            if (rows.isEmpty()) Say(broken ?: if (before) "Counting has not started yet" else "Point the camera at the room", "")
            rows.forEach { p -> val m = s.marks[p.id]; Say(s.called(p), if (m == null) "" else if (!m.present) "Taken off by hand" else if (m.device.isNotEmpty() && m.device != s.link?.phone) "Skipped, counted by ${m.device}" else "Counted at ${clock(m.at)}", dot = if (p.unknown) Orange else if (m?.present == true && (m.device.isEmpty() || m.device == s.link?.phone)) Green else C.off) }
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

/**
 * The camera with its panel: under the picture on a phone held upright, beside it in a wide window.
 * A panel too tall for a low window scrolls.
 */
@Composable
fun CameraPage(content: @Composable BoxScope.(picture: Modifier, panel: Modifier) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
    val wide = maxWidth > maxHeight && maxWidth >= 560.dp
    val side = if (wide) min(360.dp, maxWidth * 0.48f) else 0.dp
    val panel = (if (wide) Modifier.align(Alignment.CenterEnd).width(side).fillMaxHeight().verticalScroll(rememberScrollState(), reverseScrolling = true).statusBarsPadding()
        else Modifier.align(Alignment.BottomCenter).widthIn(max = PageWidth).heightIn(max = maxHeight * 0.66f).verticalScroll(rememberScrollState(), reverseScrolling = true))
        .navigationBarsPadding().padding(12.dp)
    content(Modifier.fillMaxSize().padding(end = side), panel)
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
fun Named(name: String, id: String, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) = Column(modifier) {
    T(name, weight = FontWeight.SemiBold, lines = lines)
    if (id.isNotEmpty()) T(id, size = 13.sp, color = C.sub)
}

/** Opens someone's photo, with a way to their details. */
@Composable
fun PhotoDialog(repo: Repo, p: Person, edit: () -> Unit, close: () -> Unit) {
    val (pic, note) = photoOf(repo, p)
    Dialog(close) {
        Column(Modifier.clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(C.chip), Alignment.Center) {
                if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else T(note, Modifier.padding(20.dp), 15.sp, C.sub, align = TextAlign.Center)
            }
            T(p.name, Modifier.padding(top = 14.dp), 20.sp, weight = FontWeight.Bold, align = TextAlign.Center)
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
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
            item { Dashed("Add a person") { nav.go("add") } }
            if (s.people.isNotEmpty()) item { Card(Modifier.padding(top = 12.dp)) { Field("Search", find, "Name or ID", KeyboardOptions(autoCorrectEnabled = false)) { find = it } } }
            groups.asReversed().forEach { (title, list) ->
                item(title) { Head(title, Modifier.padding(top = 10.dp)) { T("${list.size}", size = 14.sp, color = C.sub) } }
                val order = list.sortedByDescending { it.unknown }
                itemsIndexed(order, { _, p -> p.id }) { i, p ->
                    Rows(i, order.size) {
                        Row(Modifier.fillMaxWidth().clickable { nav.go("edit:${p.id}") }.defaultMinSize(minHeight = 62.dp).padding(start = 14.dp, end = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                            Initials(p)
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
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop, bottom = 140.dp)) {
            item {
                Card {
                    Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Tile(Glyph.People, size = 58.dp)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.Bottom) { T("$here", size = 44.sp, weight = FontWeight.Bold); T("of ${s.people.size} present", Modifier.padding(start = 8.dp, bottom = 9.dp), color = C.sub) }
                            T("${hm(x.start)} till ${hm(x.end)}" + if (x.room.isNotEmpty()) ", ${x.room}" else "", size = 14.sp, color = C.sub)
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
        Floating { Pill("Export to Excel", Modifier.weight(1f), glyph = Glyph.Sheet) { nav.go("export") } }
    }
    photo?.let { p -> PhotoDialog(repo, p, { photo = null; nav.go("edit:${p.id}") }) { photo = null } }
}

// ---- details ----

@Composable
private fun Details(name: String, setName: (String) -> Unit, birthday: String, setBirthday: (String) -> Unit, gender: String, note: String?, setGender: (String) -> Unit, hint: String = "Type a name") {
    val context = LocalContext.current
    Card {
        Field("Name", name, hint, KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false)) { setName(it.take(80)) }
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
    val (pic, text) = photoOf(repo, p)
    fun save(asIs: Boolean) {
        busy = true
        scope.launch { try { repo.edit(p.id, name, birthday, gender, asIs); nav.back() } catch (e: SameName) { same = e.others } catch (e: IOException) { note = why(e) } finally { busy = false } }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().padding(horizontal = 18.dp).padding(top = PageTop + 4.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(216.dp).clip(RoundedCornerShape(40.dp)).background(C.card).then(if (p.unknown) Modifier.border(3.dp, Orange, RoundedCornerShape(40.dp)) else Modifier), Alignment.Center) { if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else T(text, Modifier.padding(16.dp), 15.sp, C.sub, align = TextAlign.Center) }
            T(if (p.unknown) "Who is this?" else p.name, Modifier.padding(top = 14.dp), 21.sp, weight = FontWeight.Bold, align = TextAlign.Center)
            T(if (p.num == 0L) "ID after sync" else p.pid + if (p.was.isEmpty()) "" else ", also had " + p.was.joinToString { showNumber(it) }, Modifier.padding(bottom = 4.dp), 14.sp, C.sub, align = TextAlign.Center)
            Row(Modifier.padding(top = 2.dp, bottom = 20.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Dot(if (p.status == "new") Orange else Green); T(if (p.status == "new") "On the New page of the sheet" else "On the Regular page of the sheet", size = 14.sp, color = C.sub) }
            if (p.unknown && s.people.any { !it.unknown }) Card(Modifier.padding(bottom = 14.dp)) { Feature(Glyph.People, "Already registered?", "Pick who it is from the photos", Modifier.clickable { nav.go("same:${p.id}") }) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) } }
            Details(name, { name = it }, birthday, { birthday = it }, gender, if (p.unknown && !touched && gender != "") "Guessed from photo" else null, { gender = it; touched = true }, p.name)
        }
        TitleBar(if (p.unknown) p.name else "Edit person", nav::back)
        Floating { Pill(if (busy) "Saving" else "Save", Modifier.weight(1f), enabled = name.isNotBlank() && !busy, glyph = Glyph.Check) { save(false) } }
    }
    same?.let { others ->
        Dialog({ same = null }) {
            Column(Modifier.clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).verticalScroll(rememberScrollState()).padding(22.dp), Arrangement.spacedBy(10.dp)) {
                T("${others[0].name} already exists", size = 20.sp, weight = FontWeight.Bold)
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
    Notice(note) { note = null }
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
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop + 4.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Portrait(repo, p, Modifier.size(132.dp))
                    T("Who is this?", Modifier.padding(top = 12.dp), 21.sp, weight = FontWeight.Bold)
                    T("Not sure? Go back and they stay ${p.name}.", Modifier.padding(top = 2.dp, bottom = 16.dp), 14.sp, C.sub, align = TextAlign.Center)
                    Card { Field("Search", find, "Name or ID", KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false)) { find = it } }
                    T(if (list.isEmpty()) "Nobody by that name or ID" else "Most alike first", Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp), 14.sp, C.sub)
                }
            }
            items(list, { it.id }) { o ->
                Column(Modifier.clip(RoundedCornerShape(22.dp)).clickable(enabled = !busy) { pick = o }.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Portrait(repo, o, Modifier.fillMaxWidth().aspectRatio(1f))
                    T(o.name, Modifier.padding(start = 4.dp, end = 4.dp, top = 7.dp), 14.sp, weight = FontWeight.SemiBold, align = TextAlign.Center, lines = 2)
                    T(o.pid, size = 12.sp, color = C.sub)
                }
            }
        }
        TitleBar(p.name, nav::back)
    }
    pick?.let { o ->
        Dialog({ pick = null }) {
            Column(Modifier.clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).padding(22.dp), Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    listOf(p, o).forEach { x -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Portrait(repo, x, Modifier.fillMaxWidth().aspectRatio(1f)); T(x.name, Modifier.padding(top = 7.dp), 14.sp, C.sub, align = TextAlign.Center, lines = 2); T(x.pid, size = 12.sp, color = C.sub) } }
                }
                T("Is this ${s.called(o)}?", Modifier.padding(top = 4.dp), 20.sp, weight = FontWeight.Bold)
                T("${p.name} and their attendance move to ${s.called(o)}, and the app learns this look. That cannot be undone.", Modifier.padding(bottom = 8.dp), 15.sp, C.sub)
                Pill("Yes, same person", Modifier.fillMaxWidth()) {
                    pick = null; busy = true
                    scope.launch { try { repo.merge(o.id, p.id); nav.back(); nav.back() } catch (e: IOException) { note = why(e) } finally { busy = false } }
                }
                Pill("No", Modifier.fillMaxWidth(), main = false) { pick = null }
            }
        }
    }
    Notice(note) { note = null }
}

/** Registered people, the ones who look most like [p] first. */
fun alike(p: Person, people: List<Person>): List<Person> =
    people.filter { !it.unknown && it.id != p.id }.map { o -> o to (p.faces.maxOfOrNull { a -> o.faces.maxOfOrNull { Faces.same(a, it) } ?: -1f } ?: -1f) }
        .sortedWith(compareBy({ -it.second }, { it.first.name.lowercase() })).map { it.first }

/** Someone's photo in a rounded square, or their initials without one. */
@Composable
private fun Portrait(repo: Repo, p: Person, modifier: Modifier) {
    val (pic, _) = photoOf(repo, p)
    Box(modifier.clip(RoundedCornerShape(22.dp)).background(C.chip).then(if (p.unknown) Modifier.border(3.dp, Orange, RoundedCornerShape(22.dp)) else Modifier), Alignment.Center) {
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().padding(horizontal = 18.dp).padding(top = PageTop + 4.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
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
        TitleBar("Add a person", nav::back)
        Floating { Pill(if (busy) "Saving" else "Save", Modifier.weight(1f), enabled = done && name.isNotBlank() && !busy, glyph = Glyph.Check) { save(false) } }
    }
    dup?.let { Ask("Already registered?", "This face looks like $it.", "Add anyway", "Cancel", { dup = null }) { dup = null; save(true) } }
    Notice(note) { note = null }
}

// ---- export ----

@Composable
fun ExportPage(repo: Repo, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = YearMonth.from(dayAndMinute(repo.now()).first)
    var month by rememberSaveable { mutableStateOf(now.toString()) }
    var pages by remember { mutableStateOf<Map<String, List<SheetRow>>?>(null) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val m = YearMonth.parse(month)
    val file = "Attendance $month.xlsx"
    LaunchedEffect(month) {
        pages = null
        try { val j = repo.month(month); pages = listOf("regular", "new").associateWith { k -> j.getJSONArray(k).map { SheetRow(optString("id"), getString("name"), getJSONArray("days").let { d -> (0 until d.length()).map { d.getInt(it) }.toSet() }) } } } catch (e: IOException) { note = why(e) }
    }
    fun get(then: suspend (ByteArray) -> Unit) { busy = true; scope.launch { try { then(repo.sheet(month)) } catch (e: IOException) { note = why(e) } finally { busy = false } } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 18.dp).padding(top = PageTop, bottom = 130.dp), Arrangement.spacedBy(12.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val list = pages?.get(if (page == 0) "regular" else "new")
                Card { Preview(m, if (m == now) dayAndMinute(repo.now()).first.dayOfMonth else m.lengthOfMonth(), list) }
                Spacer(Modifier.height(12.dp))
                Segments(listOf("Regular", "New"), page) { page = it }
            }
            Column {
                Head("Month")
                Card {
                    Row(Modifier.fillMaxWidth().padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Small(Glyph.Back, "Previous month") { month = m.minusMonths(1).toString() }
                        T(m.title(), size = 17.sp, weight = FontWeight.SemiBold)
                        if (m < now) Small(Glyph.Next, "Next month") { month = m.plusMonths(1).toString() } else Spacer(Modifier.width(44.dp))
                    }
                }
            }
            Column {
                Head("File")
                Card { Feature(Glyph.Sheet, file, "Saves to Downloads") }
            }
        }
        TitleBar("Export to Excel", nav::back)
        Floating {
            Pill("Share", Modifier.weight(1f), main = false, enabled = !busy, glyph = Glyph.Share) { get { b -> share(context, file, b) } }
            Pill("Save", Modifier.weight(1f), enabled = !busy, glyph = Glyph.Save) { get { b -> save(context, file, b); note = "Saved in Downloads as $file" } }
        }
    }
    Notice(note) { note = null }
}

internal class SheetRow(val id: String, val name: String, val days: Set<Int>)

/** A corner of the sheet: up to five people, four days and the daily count. */
@Composable
internal fun Preview(m: YearMonth, today: Int, list: List<SheetRow>?) {
    val last = (list?.flatMap { it.days }?.maxOrNull() ?: today).coerceAtLeast(4)
    val days = last - 3..last
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp).semantics(mergeDescendants = true) { contentDescription = "Preview of the ${m.title()} sheet" }) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T(m.title(), size = 17.sp, weight = FontWeight.Bold)
            if (!list.isNullOrEmpty()) T(if (list.size == 1) "1 person" else "${list.size} people", size = 13.sp, color = C.sub)
        }
        PreviewRow("ID", "Name", days.map { "$it" }, C.text, FontWeight.SemiBold)
        Box(Modifier.fillMaxWidth().height(140.dp)) {
            if (list != null && list.isEmpty()) T("Nobody on this page", Modifier.padding(top = 12.dp), 14.sp, C.sub)
            Column { list?.take(5)?.forEach { r -> PreviewRow(r.id, r.name, days.map { if (it in r.days) "\u25CF" else "" }, C.sub, FontWeight.Normal) } }
        }
        PreviewRow("", "Present", days.map { d -> if (list == null) "" else "${list.count { d in it.days }}" }, C.text, FontWeight.Bold)
    }
}

@Composable
private fun PreviewRow(id: String, name: String, cells: List<String>, color: Color, weight: FontWeight) = Column {
    Row(Modifier.fillMaxWidth().height(27.dp), verticalAlignment = Alignment.CenterVertically) {
        T(id, Modifier.width(66.dp), 11.sp, C.sub, weight, lines = 1)
        T(name, Modifier.weight(1f), 13.sp, color, weight, lines = 1)
        cells.forEach { T(it, Modifier.width(28.dp), if (it == "\u25CF") 10.sp else 13.sp, C.text, weight, TextAlign.Center) }
    }
    if (name != "Present") Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
}

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

private suspend fun save(context: Context, name: String, b: ByteArray) = withContext(Dispatchers.IO) {
    val r = context.contentResolver
    val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, XLSX); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS) }) ?: throw IOException("The file could not be saved")
    r.openOutputStream(u)?.use { it.write(b) } ?: throw IOException("The file could not be saved")
}

private suspend fun share(context: Context, name: String, b: ByteArray, type: String = XLSX) {
    val u = withContext(Dispatchers.IO) { val f = File(context.cacheDir, "sheets").apply { deleteRecursively(); mkdirs() }.resolve(name); f.writeBytes(b); FileProvider.getUriForFile(context, "${context.packageName}.files", f) }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}
