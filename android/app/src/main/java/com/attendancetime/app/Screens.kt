package com.attendancetime.app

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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.min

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
    val nav = Nav(rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf(start) })
    val page = nav.pages.last()
    BackHandler(nav.pages.size > 1) { nav.back() }
    LightBars(page == "home" || page == "scan")
    LaunchedEffect(s.link == null) { if (s.loaded && s.link == null) nav.home() }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        when {
            !s.loaded -> {}
            s.link == null -> PairPage(repo, null)
            page == "scan" -> ScanPage(repo, faces, s, nav)
            page == "result" -> ResultPage(repo, s, nav)
            page == "people" -> PeoplePage(repo, s, nav)
            page == "add" -> AddPage(repo, faces, nav)
            page == "export" -> ExportPage(repo, nav)
            page == "server" -> ServerPage(repo, s, nav)
            page.startsWith("edit:") -> EditPage(repo, s, page.drop(5), nav)
            else -> HomePage(repo, s, nav)
        }
    }
}

/** White status bar icons over the dark logo and the camera. */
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
    var stop by remember { mutableStateOf(repo.stopAtEnd) }
    var sound by remember { mutableStateOf(repo.sound) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val day = LocalDate.parse(date)

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hero = maxWidth * 1.13f
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(hero * 0.965f)) {
                    // The logo sinks and fades as the page scrolls up over it.
                    Box(Modifier.fillMaxWidth().requiredHeight(hero).align(Alignment.TopCenter).graphicsLayer {
                        val p = (scroll.value / 270.dp.toPx()).coerceIn(0f, 1f)
                        alpha = 1 - p; translationY = min(scroll.value.toFloat(), 330.dp.toPx()) * 0.45f; scaleX = 1 - p * 0.08f; scaleY = scaleX
                        compositingStrategy = CompositingStrategy.Offscreen
                    }.drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0f to Color.Black, 0.72f to Color.Black, 0.79f to Color.Black.copy(alpha = 0.8f), 0.88f to Color.Black.copy(alpha = 0.4f), 0.95f to Color.Black.copy(alpha = 0.12f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    }.background(Color.Black)) {
                        Image(painterResource(R.drawable.logo), "Attendance Time", Modifier.fillMaxWidth().aspectRatio(1f).offset(y = 8.dp), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 132.dp).navigationBarsPadding(), Arrangement.spacedBy(20.dp)) {
                    Column {
                        Head("Session")
                        Card {
                            Item("Date", Modifier.clickable { focus.clearFocus(); open = if (open == "date") "" else "date" }) { T(day.long(), color = C.blue, weight = FontWeight.Medium) }
                            if (open == "date") Month(day) { date = it.toString(); open = "" }
                            Line()
                            Item("Time") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TimeChip(hm(from), "Start time", open == "from") { focus.clearFocus(); open = if (open == "from") "" else "from" }
                                    T("till", size = 15.sp, color = C.sub)
                                    TimeChip(hm(till), "End time", open == "till") { focus.clearFocus(); open = if (open == "till") "" else "till" }
                                }
                            }
                            if (open == "from") Wheels(from) { from = it.coerceAtMost(1425); if (till <= from) till = min(1439, from + 60) }
                            if (open == "till") Wheels(till) { if (it > from) till = it }
                            Line()
                            Item("Room") {
                                BasicTextField(room, { room = it.take(60) }, Modifier.width(200.dp).semantics { contentDescription = "Room" }, textStyle = TextStyle(color = C.blue, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End), singleLine = true, cursorBrush = SolidColor(C.blue), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                            }
                        }
                    }
                    Column {
                        Head("Counting")
                        Card {
                            Toggle("Stop at end time", "Closes the count at ${hm(till)}", stop) { stop = it; repo.stopAtEnd = it }
                            Line()
                            Toggle("Sound when counted", "Short beep for each new person", sound) { sound = it; repo.sound = it }
                        }
                    }
                    Column {
                        Head("Server")
                        Card {
                            Item(s.link?.server ?: "", Modifier.clickable { nav.go("server") }, if (s.waiting > 0) "${s.waiting} waiting to be sent" else "${s.phones} ${if (s.phones == 1) "phone" else "phones"} paired", 72.dp) {
                                T(if (s.online) "Connected" else "Not connected", size = 15.sp, color = if (s.online) C.good else C.bad, weight = FontWeight.Medium)
                            }
                        }
                    }
                    Column {
                        Head("Records")
                        Card {
                            val u = s.people.count { it.unknown }
                            Item("People", Modifier.clickable { nav.go("people") }, "${s.people.size} registered" + if (u > 0) ", $u unknown" else "", 72.dp)
                            Line()
                            Item("Export to Excel", Modifier.clickable { nav.go("export") }, "One file per month", 72.dp)
                        }
                    }
                    if (s.sessions.isNotEmpty()) Column {
                        Head("Past sessions")
                        Card {
                            s.sessions.take(8).forEach { x ->
                                Item(LocalDate.parse(x.date).long(), Modifier.clickable { repo.show(x); nav.go("result") }, "${hm(x.start)} till ${hm(x.end)}", 60.dp) { T("${x.count} present", size = 15.sp, color = C.sub) }
                            }
                        }
                    }
                }
            }
        }
        // Collapsed title
        val p by remember { derivedStateOf { scroll.value } }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val f = with(density) { (p / 270.dp.toPx()).coerceIn(0f, 1f) }
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0.7f to C.bg.copy(alpha = f), 1f to C.bg.copy(alpha = 0f)))) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Attendance Time", Modifier.weight(1f).alpha(((f - 0.7f) / 0.3f).coerceIn(0f, 1f)).semantics { heading() }, 21.sp, weight = FontWeight.SemiBold)
                Round(Glyph.Plus, "Add a person") { nav.go("add") }
            }
        }
        val problem = when {
            day != today -> if (day < today) "Date has passed" else "Not today"
            minute >= till -> "End time has passed"
            else -> null
        }
        Floating {
            Pill(problem ?: if (busy) "Starting" else "Start counting", Modifier.weight(1f), enabled = problem == null && !busy) {
                focus.clearFocus(); busy = true; repo.room = room.trim(); repo.hours = from to till
                scope.launch {
                    try { repo.begin(date, from, till, room.trim()); nav.go("scan") } catch (e: IOException) { note = why(e) } finally { busy = false }
                }
            }
        }
    }
    Notice(note) { note = null }
}

@Composable
private fun TimeChip(text: String, label: String, on: Boolean, click: () -> Unit) =
    Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) C.soft else Color.Transparent).clickable(onClick = click).semantics { contentDescription = "$label $text" }.padding(horizontal = 10.dp), Alignment.Center) { T(text, color = C.blue, weight = FontWeight.Medium) }

@Composable
private fun Month(day: LocalDate, pick: (LocalDate) -> Unit) {
    var m by remember { mutableStateOf(YearMonth.from(day)) }
    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Step("Previous", "Previous month") { m = m.minusMonths(1) }
            T(m.title(), size = 16.sp, weight = FontWeight.SemiBold)
            Step("Next", "Next month") { m = m.plusMonths(1) }
        }
        Row { "SMTWTFS".forEach { T(it.toString(), Modifier.weight(1f), 13.sp, C.sub, align = TextAlign.Center) } }
        val lead = m.atDay(1).dayOfWeek.value % 7
        for (w in 0 until (lead + m.lengthOfMonth() + 6) / 7) Row {
            for (i in 0 until 7) {
                val d = w * 7 + i - lead + 1
                Box(Modifier.weight(1f).height(44.dp), Alignment.Center) {
                    if (d in 1..m.lengthOfMonth()) {
                        val on = m.atDay(d) == day
                        Box(Modifier.size(42.dp).clip(CircleShape).background(if (on) C.button else Color.Transparent).clickable { pick(m.atDay(d)) }, Alignment.Center) { T("$d", size = 16.sp, color = if (on) Color.White else C.text, weight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(text: String, label: String, click: () -> Unit) = Box(Modifier.height(44.dp).clip(CircleShape).clickable(onClick = click).semantics { contentDescription = label }.padding(horizontal = 12.dp), Alignment.Center) { T(text, size = 15.sp, color = C.blue, weight = FontWeight.Medium) }

@Composable
private fun Wheels(v: Int, set: (Int) -> Unit) = Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.Center, Alignment.CenterVertically) {
    Wheel(listOf(-1, 0, 1).map { (v / 60 + it + 24) % 24 }, { "$it" }) { set(it * 60 + v % 60) }
    T(":", Modifier.padding(horizontal = 16.dp), 28.sp, weight = FontWeight.SemiBold)
    val q = v % 60 / 5 * 5
    Wheel(listOf(-5, 0, 5).map { (q + it + 60) % 60 }, { "%02d".format(it) }) { set(v / 60 * 60 + it) }
}

@Composable
private fun Wheel(values: List<Int>, text: (Int) -> String, pick: (Int) -> Unit) = Column(Modifier.width(84.dp)) {
    values.forEachIndexed { i, x -> Box(Modifier.fillMaxWidth().height(44.dp).clip(CircleShape).clickable { pick(x) }, Alignment.Center) { T(text(x), size = if (i == 1) 28.sp else 20.sp, color = if (i == 1) C.text else C.sub, weight = if (i == 1) FontWeight.SemiBold else FontWeight.Normal) } }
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
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().padding(horizontal = 12.dp).padding(top = 76.dp, bottom = 130.dp)) {
            Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF3B424D))) {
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
                    drawPath(p, Color.White, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            T("Scan the code on the PC", Modifier.fillMaxWidth().padding(top = 20.dp), 20.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
            T(error ?: "Open Attendance Server and choose Pair a phone. Both must be on the same Wi-Fi.", Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp), 15.sp, if (error != null) C.bad else C.sub, align = TextAlign.Center)
            Head("Or type the code")
            Card {
                Field("Pairing code", code, "ABCD-2345", KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false)) { code = it.take(9) }
                if (askAddress) { Line(); Field("PC address", address, "192.168.1.20") { address = it.trim() } }
                Line()
                Field("Name for this phone", name) { name = it.take(40) }
            }
        }
        if (done != null) TitleBar("Pair with server", done) else Box(Modifier.fillMaxWidth().background(C.bg).statusBarsPadding().padding(start = 28.dp, top = 8.dp, bottom = 12.dp)) { T("Pair with server", Modifier.padding(vertical = 8.dp).semantics { heading() }, 21.sp, weight = FontWeight.SemiBold) }
        Floating {
            Pill(if (busy) "Pairing" else "Pair", Modifier.weight(1f), enabled = !busy && Api.cleanCode(code).length == 8) {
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
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(top = 76.dp, start = 12.dp, end = 12.dp)) {
            Card {
                Item("Server") { T(s.link?.server ?: "", size = 15.sp, color = C.sub) }; Line()
                Item("Address") { T(s.link?.host ?: "", size = 15.sp, color = C.sub) }; Line()
                Item("This phone") { T(s.link?.phone ?: "", size = 15.sp, color = C.sub) }; Line()
                Item("Status") { T(if (s.online) "Connected" else "Not connected", size = 15.sp, color = if (s.online) C.good else C.bad) }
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
    LaunchedEffect(after && repo.stopAtEnd || session.closed) { if (after && repo.stopAtEnd || session.closed) finish() }

    val here = s.people.count { s.marks[it.id]?.present == true }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraBox(Modifier.fillMaxSize()) { f ->
            try {
                val found = faces.find(f)
                if (counting) {
                    val seen = tracker.update(f, found, match, System.currentTimeMillis())
                    val new = seen.known.count { it.id !in live.marks } + seen.fresh.size
                    repo.counted(seen.known)
                    val ids = seen.known.map { it.id } + seen.fresh.map { (t, n) -> repo.unknown(n).also { t.person = it }.id }
                    val view2 = tracker.tracks.map { it.face to it.person?.id }
                    scope.launch {
                        ids.forEach { recent.remove(it); recent.add(0, it) }
                        boxes = (f.w to f.h) to view2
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
                val c = if (p == null) Color.White.copy(alpha = 0.55f) else if (p.unknown) Color(0xFFFFC46B) else Color.White
                drawRoundRect(c, Offset(x, y), Size(w, w), CornerRadius(min(w / 4, 16.dp.toPx())), Stroke(2.5.dp.toPx(), pathEffect = if (p?.unknown == true) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())) else null))
                if (p != null) {
                    val t = pen.measure(if (p.unknown) p.name else p.name.substringBefore(' '), TextStyle(Color(0xFF17171A), 13.sp, FontWeight.SemiBold), maxLines = 1)
                    val tw = t.size.width + 18.dp.toPx(); val th = 23.dp.toPx()
                    val tx = (x + w / 2 - tw / 2).coerceIn(4.dp.toPx(), max(4.dp.toPx(), size.width - tw - 4.dp.toPx()))
                    drawRoundRect(c, Offset(tx, y - th - 6.dp.toPx()), Size(tw, th), CornerRadius(th / 2))
                    drawText(t, topLeft = Offset(tx + 9.dp.toPx(), y - th - 6.dp.toPx() + (th - t.size.height) / 2))
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB0101318), Color.Transparent))).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp)) {
            Round(Glyph.Back, "Stop and go back") { repo.endCounting(); nav.back() }
            Column(Modifier.align(Alignment.Center).padding(horizontal = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(LocalDate.parse(session.date).long(), color = Color.White, weight = FontWeight.SemiBold)
                T("${hm(session.start)} till ${hm(session.end)}" + if (s.counting > 1) ", ${s.counting} phones counting" else "", size = 14.sp, color = Color.White, align = TextAlign.Center)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(C.card).padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                Row(verticalAlignment = Alignment.Bottom) { T("$here", size = 50.sp, weight = FontWeight.SemiBold); T("of ${s.people.size} present", Modifier.padding(start = 8.dp, bottom = 9.dp), color = C.sub) }
                T(when { before -> "Starts at ${hm(session.start)}"; after -> "Past end time"; else -> left(session.end - minute) }, Modifier.padding(bottom = 10.dp), 14.sp, C.sub)
            }
            Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(C.line))
            val rows = recent.mapNotNull { repo.current(it) }.distinctBy { it.id }.take(2)
            if (rows.isEmpty()) Say(broken ?: if (before) "Counting has not started yet" else "Point the camera at the room", "")
            rows.forEach { p -> val m = s.marks[p.id]; Say(p.name, if (m == null) "" else if (!m.present) "Taken off by hand" else if (m.device.isNotEmpty() && m.device != s.link?.phone) "Skipped, counted by ${m.device}" else "Counted at ${clock(m.at)}") }
            if (!s.online) Say("Not connected", if (s.waiting > 0) "${s.waiting} saved, sent later" else "Still counting", C.bad)
            val u = s.people.count { it.unknown && s.marks[it.id]?.present == true }
            if (u > 0) Row(Modifier.fillMaxWidth().padding(start = 12.dp).height(46.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(if (u == 1) "1 unknown person" else "$u unknown people", size = 16.sp); Step("View", "View unknown people") { nav.go("people") } }
            Pill("Finish", Modifier.padding(top = 8.dp).fillMaxWidth()) { finish() }
        }
    }
}

@Composable
private fun Say(a: String, b: String, color: Color = C.sub) = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(42.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    T(a, Modifier.weight(1f), 16.sp, lines = 1)
    if (b.isNotEmpty()) T(b, size = 14.sp, color = color, lines = 1)
}

// ---- lists of people ----

/** Opens someone's photo, with a way to their details. */
@Composable
fun PhotoDialog(repo: Repo, p: Person, edit: () -> Unit, close: () -> Unit) {
    val (pic, note) = photoOf(repo, p)
    Dialog(close) {
        Column(Modifier.clip(RoundedCornerShape(32.dp)).background(C.card).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(C.chip), Alignment.Center) {
                if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else T(note, Modifier.padding(20.dp), 15.sp, C.sub, align = TextAlign.Center)
            }
            T(p.name, Modifier.padding(top = 14.dp, bottom = 16.dp), 20.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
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
    val groups = listOf("Regular" to s.people.filter { it.status == "regular" }, "New" to s.people.filter { it.status == "new" }).filter { it.second.isNotEmpty() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 80.dp, bottom = 140.dp)) {
            groups.asReversed().forEach { (title, list) ->
                item(title) { Head("$title, ${list.size}", Modifier.padding(top = 8.dp)) }
                val order = list.sortedByDescending { it.unknown }
                itemsIndexed(order, { _, p -> p.id }) { i, p ->
                    Rows(i, order.size) {
                        Row(Modifier.fillMaxWidth().clickable { nav.go("edit:${p.id}") }.defaultMinSize(minHeight = 64.dp).padding(start = 20.dp, end = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                            Initials(if (p.unknown) "?" else p.name, i)
                            T(p.name, Modifier.weight(1f), color = if (p.unknown) C.bad else C.text)
                            Row { PersonButtons(p, nav) { photo = it } }
                        }
                    }
                }
                item("$title-gap") { Spacer(Modifier.height(16.dp)) }
            }
            if (groups.isEmpty()) item { T("Nobody yet. Start counting and new faces are added by themselves.", Modifier.fillMaxWidth().padding(40.dp), 16.sp, C.sub, align = TextAlign.Center) }
        }
        TitleBar("People", nav::back)
        Floating { Pill("Add a person", Modifier.weight(1f)) { nav.go("add") } }
    }
    photo?.let { p -> PhotoDialog(repo, p, { photo = null; nav.go("edit:${p.id}") }) { photo = null } }
}

/** One row of a long rounded card. */
@Composable
private fun Rows(i: Int, n: Int, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (i == 0) 28.dp else 0.dp, if (i == 0) 28.dp else 0.dp, if (i == n - 1) 28.dp else 0.dp, if (i == n - 1) 28.dp else 0.dp)).background(C.card)) { if (i > 0) Line(); content() }

@Composable
fun ResultPage(repo: Repo, s: AppState, nav: Nav) {
    val x = s.session ?: run { LaunchedEffect(Unit) { nav.home() }; return }
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var photo by remember { mutableStateOf<Person?>(null) }
    val here = s.people.count { s.marks[it.id]?.present == true }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 76.dp, bottom = 140.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) { T("$here", size = 58.sp, weight = FontWeight.SemiBold); T("of ${s.people.size} present", Modifier.padding(start = 10.dp, bottom = 11.dp), 18.sp, C.sub) }
                    T("${hm(x.start)} till ${hm(x.end)}" + if (x.room.isNotEmpty()) ", ${x.room}" else "", size = 15.sp, color = C.sub)
                    if (s.waiting > 0) T("${s.waiting} not sent yet. Keep the app open on the same Wi-Fi.", Modifier.padding(top = 6.dp), 15.sp, C.bad)
                }
            }
            item { Head("Tap a name to correct it", Modifier.padding(top = 10.dp)) }
            val order = s.people.sortedByDescending { it.unknown }
            itemsIndexed(order, { _, p -> p.id }) { i, p ->
                Rows(i, order.size) {
                    val m = s.marks[p.id]?.takeIf { it.present }
                    Row(Modifier.fillMaxWidth().clickable { scope.launch { try { repo.correct(p.id, m == null) } catch (e: IOException) { note = why(e) } } }.defaultMinSize(minHeight = 58.dp).padding(start = 20.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        T(p.name, Modifier.weight(1f))
                        T(if (m == null) "Not seen" else if (m.manual) "By hand" else clock(m.at), size = 15.sp, color = if (m == null) C.bad else C.sub, weight = if (m == null) FontWeight.SemiBold else FontWeight.Normal)
                        Row { PersonButtons(p, nav) { photo = it } }
                    }
                }
            }
        }
        TitleBar(LocalDate.parse(x.date).long(), nav::back)
        Floating { Pill("Export to Excel", Modifier.weight(1f)) { nav.go("export") } }
    }
    photo?.let { p -> PhotoDialog(repo, p, { photo = null; nav.go("edit:${p.id}") }) { photo = null } }
    Notice(note) { note = null }
}

// ---- details ----

@Composable
private fun Details(name: String, setName: (String) -> Unit, birthday: String, setBirthday: (String) -> Unit, gender: String, note: String?, setGender: (String) -> Unit, hint: String = "") {
    val context = LocalContext.current
    Card {
        Field("Name", name, hint, KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false)) { setName(it.take(80)) }
        Line()
        Item("Birthday", Modifier.clickable {
            val d = runCatching { LocalDate.parse(birthday) }.getOrDefault(LocalDate.of(2000, 1, 1))
            DatePickerDialog(context, { _, y, m, dd -> setBirthday(LocalDate.of(y, m + 1, dd).toString()) }, d.year, d.monthValue - 1, d.dayOfMonth).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
        }) { T(runCatching { LocalDate.parse(birthday).short() }.getOrDefault("Not set"), color = C.blue, weight = FontWeight.Medium) }
        Line()
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 76.dp).padding(start = 20.dp, end = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("Gender"); if (note != null) T(note, size = 14.sp, color = C.sub) }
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
    var same by remember { mutableStateOf<Person?>(null) }
    var busy by remember { mutableStateOf(false) }
    val (pic, text) = photoOf(repo, p)
    fun save(asIs: Boolean) {
        busy = true
        scope.launch { try { repo.edit(p.id, name, birthday, gender, asIs); nav.back() } catch (e: SameName) { same = e.other } catch (e: IOException) { note = why(e) } finally { busy = false } }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().padding(horizontal = 12.dp).padding(top = 84.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(232.dp).clip(RoundedCornerShape(36.dp)).background(C.card), Alignment.Center) { if (pic != null) Image(pic, "Photo of ${p.name}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else T(text, Modifier.padding(16.dp), 15.sp, C.sub, align = TextAlign.Center) }
            T(if (p.unknown) "Who is this?" else p.name, Modifier.padding(top = 16.dp), 20.sp, weight = FontWeight.SemiBold)
            T(if (p.status == "new") "On the New page of the sheet" else "On the Regular page of the sheet", Modifier.padding(top = 3.dp, bottom = 22.dp), 15.sp, C.sub)
            Details(name, { name = it }, birthday, { birthday = it }, gender, if (p.unknown && !touched && gender != "") "Guessed from photo" else null, { gender = it; touched = true }, p.name)
        }
        TitleBar(if (p.unknown) p.name else "Edit person", nav::back)
        Floating { Pill(if (busy) "Saving" else "Save", Modifier.weight(1f), enabled = name.isNotBlank() && !busy) { save(false) } }
    }
    same?.let { o ->
        Dialog({ same = null }) {
            Column(Modifier.clip(RoundedCornerShape(32.dp)).background(C.card).padding(24.dp), Arrangement.spacedBy(10.dp)) {
                T("${o.name} already exists", size = 20.sp, weight = FontWeight.SemiBold)
                T("If this is the same person, both entries and their attendance are joined. That cannot be undone.", Modifier.padding(bottom = 8.dp), 16.sp, C.sub)
                Pill("Same person, join them", Modifier.fillMaxWidth()) { same = null; busy = true; scope.launch { try { repo.merge(o.id, p.id); nav.back() } catch (e: IOException) { note = why(e) } finally { busy = false } } }
                Pill("Different person", Modifier.fillMaxWidth(), main = false) { same = null; save(true) }
            }
        }
    }
    Notice(note) { note = null }
}

/** Three looks at one face: front, left, right. */
class Capture(private val faces: Faces) {
    val looks = ArrayList<FloatArray>()
    var photo: ByteArray? = null
    var male = 0.5f
    private var steady = 0

    /** Takes one picture in and returns what to tell the person. */
    fun add(f: Frame): String {
        val face = faces.find(f).maxByOrNull { it.w } ?: run { steady = 0; return "Point the camera at one face" }
        if (face.w < f.w * 0.16f) { steady = 0; return "Move closer" }
        val t = face.turn
        val ok = when (looks.size) { 0 -> t in -0.15f..0.15f; 1 -> t in 0.2f..0.75f; else -> t in -0.75f..-0.2f }
        if (!ok) { steady = 0; return ask() }
        if (++steady < 2) return "Hold still"
        val v = faces.describe(f, face)
        if (looks.isNotEmpty() && Faces.same(looks[0], v) < 0.3f) { steady = 0; return "Keep the same person in view" }
        if (looks.isEmpty()) { photo = faces.photo(f, face); male = faces.male(f, face) }
        looks += v; steady = 0
        return if (looks.size == 3) "Photos taken" else ask()
    }

    fun ask() = when (looks.size) { 0 -> "Look straight at the camera"; 1 -> "Turn your head to the left"; 2 -> "Now turn to the right"; else -> "Photos taken" }
}

@Composable
fun AddPage(repo: Repo, faces: Faces, nav: Nav) {
    val scope = rememberCoroutineScope()
    var cap by remember { mutableStateOf(Capture(faces)) }
    var done by remember { mutableIntStateOf(0) }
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
            try { repo.register(id, name, birthday, gender, cap.looks.toList(), cap.photo!!, force); nav.back() } catch (e: ServerError) { if (e.code == 409) dup = e.body.optString("name") else note = why(e) } catch (e: IOException) { note = why(e) } finally { busy = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().statusBarsPadding().padding(horizontal = 12.dp).padding(top = 84.dp, bottom = 130.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(252.dp), Alignment.Center) {
                Box(Modifier.size(220.dp).clip(CircleShape).background(C.chip)) {
                    val shot = remember(done >= 3) { cap.photo?.takeIf { done >= 3 }?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                    if (shot != null) Image(shot, "Photo just taken", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else CameraBox(Modifier.fillMaxSize()) { f ->
                        val c = cap
                        if (c.looks.size < 3) { val m = try { c.add(f) } catch (e: CancellationException) { throw e } catch (e: Exception) { why(e) }
                            scope.launch { say = m; done = c.looks.size; if (!touched && c.looks.isNotEmpty()) gender = if (c.male >= 0.5f) "male" else "female" } }
                    }
                }
                val line = if (C.dark) Color(0xFF3A3A41) else Color(0xFFDCDCE2); val blue = C.button
                Canvas(Modifier.fillMaxSize()) {
                    val w = 7.dp.toPx(); val o = Offset(w / 2, w / 2); val z = Size(size.width - w, size.height - w)
                    drawArc(line, 0f, 360f, false, o, z, style = Stroke(w))
                    if (done > 0) drawArc(blue, -90f, 120f * done, false, o, z, style = Stroke(w, cap = StrokeCap.Round))
                }
            }
            T(say, Modifier.padding(top = 18.dp), 20.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
            if (done < 3) T("$done of 3 photos taken", Modifier.padding(top = 3.dp, bottom = 24.dp), 15.sp, C.sub)
            else Box(Modifier.padding(bottom = 8.dp)) { Step("Take again", "Take the photos again") { cap = Capture(faces); done = 0; say = cap.ask() } }
            Details(name, { name = it }, birthday, { birthday = it }, gender, if (touched) null else if (gender.isEmpty()) "Filled in from the photo" else "Guessed from photo", { gender = it; touched = true })
        }
        TitleBar("Add a person", nav::back)
        Floating { Pill(if (busy) "Saving" else "Save", Modifier.weight(1f), enabled = done >= 3 && name.isNotBlank() && !busy) { save(false) } }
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
    var pages by remember { mutableStateOf<Map<String, List<Pair<String, Set<Int>>>>?>(null) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val m = YearMonth.parse(month)
    val file = "Attendance $month.xlsx"
    LaunchedEffect(month) {
        pages = null
        try { val j = repo.month(month); pages = listOf("regular", "new").associateWith { k -> j.getJSONArray(k).map { getString("name") to getJSONArray("days").let { d -> (0 until d.length()).map { d.getInt(it) }.toSet() } } } } catch (e: IOException) { note = why(e) }
    }
    fun get(then: suspend (ByteArray) -> Unit) { busy = true; scope.launch { try { then(repo.sheet(month)) } catch (e: IOException) { note = why(e) } finally { busy = false } } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 12.dp).padding(top = 80.dp, bottom = 130.dp), Arrangement.spacedBy(20.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val list = pages?.get(if (page == 0) "regular" else "new")
                Card(Modifier.height(222.dp)) { Preview(m, list) }
                Spacer(Modifier.height(12.dp))
                Segments(listOf("Regular", "New"), page) { page = it }
            }
            Column {
                Head("Month")
                Card { Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Step("Previous", "Previous month") { month = m.minusMonths(1).toString() }; T(m.title(), size = 18.sp, weight = FontWeight.SemiBold); if (m < now) Step("Next", "Next month") { month = m.plusMonths(1).toString() } else Spacer(Modifier.width(56.dp)) } }
            }
            Column {
                Head("File")
                Card { Item("Name") { T(file, size = 15.sp, color = C.sub) }; Line(); Item("Save to") { T("Downloads", size = 15.sp, color = C.sub) } }
            }
        }
        TitleBar("Export to Excel", nav::back)
        Floating {
            Pill("Share", Modifier.weight(1f), main = false, enabled = !busy) { get { b -> share(context, file, b) } }
            Pill("Save", Modifier.weight(1f), enabled = !busy) { get { b -> save(context, file, b); note = "Saved in Downloads as $file" } }
        }
    }
    Notice(note) { note = null }
}

@Composable
private fun Preview(m: YearMonth, list: List<Pair<String, Set<Int>>>?) {
    val ink = C.text; val sub = C.sub; val line = C.line
    val pen = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize().padding(16.dp).semantics { contentDescription = "Preview of the ${m.title()} sheet" }) {
        drawText(pen.measure(m.title(), TextStyle(ink, 17.sp, FontWeight.SemiBold)), topLeft = Offset.Zero)
        val top = 34.dp.toPx(); val names = 88.dp.toPx(); val step = (size.width - names) / m.lengthOfMonth(); val rowH = 17.dp.toPx()
        drawLine(line, Offset(0f, top), Offset(size.width, top), 1.dp.toPx())
        if (list != null && list.isEmpty()) drawText(pen.measure("Nobody on this page", TextStyle(sub, 14.sp)), topLeft = Offset(0f, top + 12.dp.toPx()))
        list?.take(((size.height - top) / rowH).toInt())?.forEachIndexed { r, (n, days) ->
            val y = top + rowH * (r + 0.62f)
            val t = pen.measure(n, TextStyle(sub, 10.sp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (names - 6.dp.toPx()).toInt()))
            drawText(t, topLeft = Offset(0f, y - t.size.height / 2))
            days.forEach { d -> drawCircle(ink, 2.4.dp.toPx(), Offset(names + step * (d - 0.5f), y)) }
        }
    }
}

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

private suspend fun save(context: Context, name: String, b: ByteArray) = withContext(Dispatchers.IO) {
    val r = context.contentResolver
    val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, XLSX); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS) }) ?: throw IOException("The file could not be saved")
    r.openOutputStream(u)?.use { it.write(b) } ?: throw IOException("The file could not be saved")
}

private suspend fun share(context: Context, name: String, b: ByteArray) {
    val u = withContext(Dispatchers.IO) { val f = File(context.cacheDir, "sheets").apply { deleteRecursively(); mkdirs() }.resolve(name); f.writeBytes(b); FileProvider.getUriForFile(context, "${context.packageName}.files", f) }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(XLSX).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}
