package com.crescendotime.attendancetime

import android.media.AudioManager
import android.media.ToneGenerator
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun spent(ms: Long): String { val s = (ms / 1000).toInt().coerceAtLeast(0); return if (s < 60) (if (s == 1) "1 second" else "$s seconds") else "${s / 60} min" + if (s % 60 > 0) " ${s % 60} s" else "" }

/** People usually here at the time of this session who have not been counted. Only for today's session. */
fun late(s: AppState, x: ExtraState, today: LocalDate): List<Person> =
    if (!x.noticing || s.session?.date != today.toString()) emptyList() else s.people.filter { it.id in x.moments.expected && s.marks[it.id]?.present != true }

private fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

// ---- home ----

/** Roll call and Moments on the home page. */
@Composable
fun TodayCard(repo: Repo, s: AppState, nav: Nav) {
    val x by repo.extra.state.collectAsStateWithLifecycle()
    val today = dayAndMinute(repo.now()).first
    val r = x.roll?.takeIf { it.ended == 0L }
    val here = x.here.count { id -> s.people.any { it.id == id } }
    Column {
        Head("Everyone together")
        Card {
            if (r != null) Feature(Glyph.Roll, "Roll call is running", if (r.missing.isEmpty()) "Everyone is accounted for" else "${r.missing.size} of ${r.expected.size} still missing", Modifier.clickable { nav.go("roll") }, dot = if (r.missing.isEmpty()) Green else Orange, fill = OrangeFill) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) }
            else Feature(Glyph.Roll, "Roll call", if (here == 0) "Ready once someone is counted today" else "Check that ${if (here == 1) "the 1 person" else "all $here people"} counted today ${if (here == 1) "is" else "are"} still with you", Modifier.clickable(here > 0) { repo.extra.startRoll(); nav.go("roll") }) { if (here > 0) Draw(Glyph.Next, 20.dp, C.sub, 2.1f) }
            if (x.noticing) {
                Line()
                val b = x.moments.birthdays.filter { it.date == today }.mapNotNull { b -> s.people.firstOrNull { it.id == b.person } }
                val say = listOfNotNull(
                    if (b.isEmpty()) null else if (b.size == 1) "${short(b[0].name.substringBefore(' '))}'s birthday is today" else "${b.size} birthdays today",
                    x.moments.away.size.takeIf { it > 0 }?.let { "$it missing lately" })
                Feature(Glyph.Heart, "Moments", if (say.isEmpty()) "Birthdays and who has been missing" else say.joinToString(" \u00B7 "), Modifier.clickable { nav.go("moments") }, dot = if (say.isEmpty()) null else Orange) { Draw(Glyph.Next, 20.dp, C.sub, 2.1f) }
            }
        }
    }
}

// ---- while counting ----

/** Slides in over the camera when someone with something to celebrate is counted. */
@Composable
fun CheerBanner(repo: Repo, recent: List<String>, modifier: Modifier = Modifier) {
    val x by repo.extra.state.collectAsStateWithLifecycle()
    val said = remember { HashSet<String>() }
    val line = remember { mutableStateListOf<Cheer>() }
    LaunchedEffect(recent.toList(), x.moments) {
        val day = dayAndMinute(repo.now()).first
        recent.forEach { id -> val p = repo.current(id) ?: return@forEach; if (p.id !in said) cheer(p, day, x)?.let { said += p.id; line += it } }
    }
    val c = line.firstOrNull()
    LaunchedEffect(c) { if (c != null) { delay(5000); line.remove(c) } }
    var last by remember { mutableStateOf<Cheer?>(null) }
    if (c != null) last = c
    AnimatedVisibility(c != null, modifier, fadeIn() + slideInVertically { it / 2 }, fadeOut() + slideOutVertically { it / 2 }) {
        last?.let {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(24.dp)).padding(12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                Tile(it.glyph, OrangeFill, 46.dp)
                Column(Modifier.weight(1f)) { T(it.title, size = 17.sp, weight = FontWeight.Bold); T(it.sub, size = 14.sp, color = C.sub) }
            }
        }
    }
}

/** "3 usually here, not seen yet", with a way to the names. */
@Composable
fun LateRow(repo: Repo, s: AppState, nav: Nav, start: androidx.compose.ui.unit.Dp = 6.dp) {
    val x by repo.extra.state.collectAsStateWithLifecycle()
    val n = late(s, x, dayAndMinute(repo.now()).first).size
    if (n > 0) Row(Modifier.fillMaxWidth().padding(start = start, end = start - 6.dp).height(46.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Dot(C.off); T("$n usually here, not seen yet", Modifier.weight(1f), weight = FontWeight.Medium, lines = 1); Chip("Who", label = "Who is usually here and not seen yet") { nav.go("moments") } }
}

/** A green glow around the picture once nobody in view is left to count. */
@Composable
fun AllSeen(all: Boolean) {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(all) { delay(if (all) 350 else 700); on = all }
    val a by animateFloatAsState(if (on) 1f else 0f, label = "glow")
    if (a > 0f) Canvas(Modifier.fillMaxSize().then(if (on) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)) {
        val w = 26.dp.toPx(); val c = Green.copy(alpha = 0.6f * a); val z = Color.Transparent
        drawRect(Brush.horizontalGradient(listOf(c, z), 0f, w), size = Size(w, size.height))
        drawRect(Brush.horizontalGradient(listOf(z, c), size.width - w, size.width), Offset(size.width - w, 0f), Size(w, size.height))
        drawRect(Brush.verticalGradient(listOf(c, z), 0f, w), size = Size(size.width, w))
        drawRect(Brush.verticalGradient(listOf(z, c), size.height - w, size.height), Offset(0f, size.height - w), Size(size.width, w))
    }
}

// ---- moments ----

@Composable
fun MomentsPage(repo: Repo, s: AppState, nav: Nav) {
    val x by repo.extra.state.collectAsStateWithLifecycle()
    val today = dayAndMinute(repo.now()).first
    val names = s.people.associateBy { it.id }
    val late = late(s, x, today)
    val away = x.moments.away.entries.mapNotNull { (id, a) -> names[id]?.let { it to a } }.sortedByDescending { it.second.missed }
    val born = x.moments.birthdays.mapNotNull { b -> names[b.person]?.let { it to b.date } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val side = ((maxWidth - 600.dp) / 2).coerceAtLeast(0.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = safe.calculateStartPadding(dir) + 18.dp + side, end = safe.calculateEndPadding(dir) + 18.dp + side, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
            if (late.isNotEmpty()) group("Not seen yet", "Usually here at this time", late) { p ->
                Who(repo, p, s.tag(p), "Not counted today") { Chip("Here", Glyph.Check, "Count ${p.name} by hand") { repo.correct(p.id, true) } }
            }
            if (away.isNotEmpty()) group("Missing lately", "Missed at least three of their usual days in a row", away) { (p, a) -> Who(repo, p, s.tag(p), "Last here ${a.last.long()}") { T(count(a.missed, "day", "days"), size = 14.sp, color = C.sub) } }
            if (born.isNotEmpty()) group("Birthdays this week", null, born) { (p, d) -> Who(repo, p, s.tag(p), if (d == today) "Today" else d.long()) { if (d == today) Draw(Glyph.Cake, 24.dp, Orange, 2f) } }
            if (late.isEmpty() && away.isEmpty() && born.isEmpty()) item { T("Nothing to point out today. Birthdays come from the details you save. It takes about two weeks of counting to learn who usually comes.", Modifier.fillMaxWidth().padding(40.dp), 15.sp, C.sub, align = TextAlign.Center) }
        }
        TitleBar("Moments", nav::back)
    }
}

private fun <E> LazyListScope.group(title: String, sub: String?, list: List<E>, row: @Composable (E) -> Unit) {
    item(title) { Column(Modifier.padding(top = 10.dp, bottom = if (sub != null) 8.dp else 0.dp)) { Head(title) { T("${list.size}", size = 14.sp, color = C.sub) }; if (sub != null) T(sub, Modifier.padding(horizontal = 4.dp), 14.sp, C.sub) } }
    itemsIndexed(list) { i, e -> Rows(i, list.size) { row(e) } }
}

@Composable
private fun Who(repo: Repo, p: Person, id: String, sub: String, end: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 66.dp).padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
    Thumb(repo, p)
    Column(Modifier.weight(1f)) { T(p.name, weight = FontWeight.SemiBold, lines = 1); if (id.isNotEmpty()) T(id, size = 13.sp, color = C.sub); T(sub, size = 14.sp, color = C.sub, lines = 1) }
    end()
}

// ---- roll call ----

@Composable
fun RollPage(repo: Repo, faces: Faces, s: AppState, nav: Nav) {
    val x by repo.extra.state.collectAsStateWithLifecycle()
    val r = x.roll ?: run { LaunchedEffect(Unit) { nav.home() }; return }
    if (r.ended != 0L) { RollEnd(repo, s, r, nav); return }
    val tracker = remember { Tracker(faces) }
    val match by rememberUpdatedState(remember(s.people) { Matcher(s.people) })
    var boxes by remember { mutableStateOf<Pair<Pair<Int, Int>, List<Pair<Face, String?>>>>((3 to 4) to emptyList()) }
    var broken by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; tone?.release() } }
    val names = s.people.associateBy { it.id }
    val all = r.expected.filter { it.person in names }
    val missing = all.filter { !it.found }.mapNotNull { names[it.person] }
    val done = missing.isEmpty() && all.isNotEmpty()
    LaunchedEffect(done) { if (done) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val compact = maxWidth > maxHeight && maxHeight < 520.dp
        CameraBox(Modifier.fillMaxSize()) { f ->
            try {
                // Strangers are left out: a roll call only looks for people the app knows.
                val seen = tracker.update(f, faces.find(f), match, System.currentTimeMillis())
                val new = repo.extra.found(seen.known.map { it.id })
                val list = tracker.tracks.map { it.face to it.person?.id }
                scope.launch { boxes = (f.w to f.h) to list; if (new > 0 && repo.sound) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }
            } catch (e: Exception) { scope.launch { broken = e.message ?: "The camera stopped" } }
        }
        AllSeen(done)
        val pen = rememberTextMeasurer()
        Canvas(Modifier.fillMaxSize()) {
            val (dim, list) = boxes
            val k = max(size.width / dim.first, size.height / dim.second)
            val ox = (size.width - dim.first * k) / 2; val oy = (size.height - dim.second * k) / 2
            for ((face, id) in list) {
                val p = id?.let { repo.current(it) }
                val w = max(face.w, face.h) * k * 1.12f
                val left = (face.x + face.w / 2) * k + ox - w / 2; val top = (face.y + face.h / 2) * k + oy - w / 2
                val c = if (p == null) Color.White.copy(alpha = 0.55f) else if (r.people[p.id]?.expected == true) Green else Cyan
                drawRoundRect(c, Offset(left, top), Size(w, w), CornerRadius(min(w / 4, 16.dp.toPx())), Stroke(2.5.dp.toPx()))
                if (p != null) {
                    val t = pen.measure(listOf(short(p.name.substringBefore(' ')), s.tag(p)).filter { it.isNotEmpty() }.joinToString(" "), TextStyle(Color(0xFF14141C), 13.sp, FontWeight.SemiBold, fontFamily = Inter), maxLines = 1)
                    val tw = t.size.width + 18.dp.toPx(); val th = 23.dp.toPx(); val tx = left + w / 2 - tw / 2; val ty = top - th - 6.dp.toPx()
                    drawRoundRect(c, Offset(tx, ty), Size(tw, th), CornerRadius(th / 2)); drawText(t, topLeft = Offset(tx + 9.dp.toPx(), ty + (th - t.size.height) / 2))
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xC70A0C12), Color.Transparent))).statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 40.dp)) {
            Small(Glyph.Back, "Back, the roll call goes on", Color.White, size = 24.dp) { nav.back() }
            Column(Modifier.align(Alignment.Center).padding(horizontal = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Roll call", size = 18.sp, color = Color.White, weight = FontWeight.Bold)
                T("Started at ${clock(r.started)}" + if (r.by.isNotEmpty() && r.by != s.link?.phone) " by ${short(r.by)}" else "", size = 14.sp, color = Color.White, align = TextAlign.Center)
            }
        }
        Column(Modifier.align(if (compact) Alignment.BottomEnd else Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).navigationBarsPadding().padding(12.dp).widthIn(max = if (compact) 360.dp else 560.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.SpaceBetween, Alignment.Bottom) {
                Row(verticalAlignment = Alignment.Bottom) { T("${all.size - missing.size}", size = 50.sp, weight = FontWeight.Bold); T("of ${all.size} found", Modifier.padding(start = 8.dp, bottom = 9.dp), color = C.sub) }
                T(if (done) "" else "${missing.size} missing", Modifier.padding(start = 8.dp, bottom = 10.dp), 14.sp, C.bad, FontWeight.SemiBold)
            }
            Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(C.line))
            if (done) Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                Tile(Glyph.Check, Brush.linearGradient(listOf(Color(0xFF3BE07F), Color(0xFF12A85A))), 46.dp)
                Column { T("Everyone is accounted for", size = 17.sp, weight = FontWeight.Bold); T("In ${spent(r.done - r.started)}", size = 14.sp, color = C.sub) }
            } else LazyColumn(Modifier.fillMaxWidth().heightIn(max = if (compact) 110.dp else 200.dp)) {
                items(missing, { it.id }) { p ->
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp).height(48.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Dot(Orange); T(s.called(p), Modifier.weight(1f), weight = FontWeight.Medium, lines = 1); Chip("Here", Glyph.Check, "${p.name} is here") { repo.extra.byHand(p.id, true) } }
                }
            }
            broken?.let { T(it, Modifier.padding(6.dp), 14.sp, C.bad) }
            if (!s.online) T("Not connected. This phone goes on by itself and shares what it found later.", Modifier.padding(horizontal = 6.dp, vertical = 6.dp), 13.sp, C.sub)
            Pill("End roll call", Modifier.padding(top = 8.dp).fillMaxWidth(), main = done, glyph = Glyph.Check) { if (done) repo.extra.endRoll() else ask = true }
        }
    }
    if (ask) Ask("End the roll call?", count(missing.size, "person is", "people are") + " still missing. It ends on every phone.", "End it", "Cancel", { ask = false }) { ask = false; repo.extra.endRoll() }
}

@Composable
private fun RollEnd(repo: Repo, s: AppState, r: Roll, nav: Nav) {
    val names = s.people.associateBy { it.id }
    val all = r.people.values.mapNotNull { x -> names[x.person]?.let { it to x } }.sortedBy { it.first.name.lowercase() }
    val missing = all.filter { it.second.expected && !it.second.found }
    val found = all.filter { it.second.expected && it.second.found }
    val extra = all.filter { !it.second.expected && it.second.found }
    BoxWithConstraints(Modifier.fillMaxSize().background(C.bg)) {
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val side = ((maxWidth - 600.dp) / 2).coerceAtLeast(0.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = safe.calculateStartPadding(dir) + 18.dp + side, end = safe.calculateEndPadding(dir) + 18.dp + side, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + PageTop, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 140.dp)) {
            item {
                Card {
                    Feature(if (missing.isEmpty()) Glyph.Check else Glyph.Roll, if (missing.isEmpty()) "Everyone was found" else count(missing.size, "person was not found", "people were not found"),
                        "${found.size} of ${found.size + missing.size}, " + if (missing.isEmpty()) "in ${spent(r.done - r.started)}" else "ended at ${clock(r.ended)}", fill = if (missing.isEmpty()) BlueFill else OrangeFill)
                }
            }
            val row: @Composable (Pair<Person, RollPerson>) -> Unit = { (p, x) -> Who(repo, p, s.tag(p), if (!x.found) "Not found" else (if (x.manual) "By hand at ${clock(x.at)}" else "Seen at ${clock(x.at)}") + if (x.device.isNotEmpty()) ", ${x.device}" else "") { Dot(if (x.found) Green else Orange) } }
            if (missing.isNotEmpty()) group("Not found", null, missing, row)
            if (found.isNotEmpty()) group("Found", null, found, row)
            if (extra.isNotEmpty()) group("Also there", "Not counted today before the roll call", extra, row)
        }
        TitleBar("Roll call, ${clock(r.started)}", nav::back)
        Floating { Pill("Done", Modifier.weight(1f)) { nav.home() } }
    }
}
