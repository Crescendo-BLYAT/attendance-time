package com.crescendotime.attendancetime

import android.content.ActivityNotFoundException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import com.crescendotime.attendancetime.update.Updater
import java.time.LocalDate

/** How far above the button the changelog fades. */
private val Fade = 48.dp

/** The newer version: what changed, and one button that downloads it and then installs it. */
@Composable
fun UpdatePage(nav: Nav) {
    val context = LocalContext.current
    var s by remember { mutableStateOf(Updater.state) }
    var ask by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        Updater.changed = { s = it }
        Updater.watching = true
        Updater.open(context)
        s = Updater.state
        onDispose { Updater.watching = false; Updater.changed = null }
    }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp, bottom = bottom), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val side = ((maxWidth - 600.dp) / 2).coerceAtLeast(0.dp)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp + side, end = 18.dp + side, top = 16.dp, bottom = Fade)) {
                    if (s.version.isNotEmpty()) {
                        item {
                            Card {
                                Row(Modifier.padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                                    Image(painterResource(R.drawable.logo), null, Modifier.size(58.dp).clip(RoundedCornerShape(17.dp)))
                                    Column(Modifier.weight(1f)) {
                                        T("Version ${s.version}", size = 19.sp, weight = FontWeight.Bold)
                                        T("You have ${s.have} \u00B7 ${s.size / 1_000_000} MB", size = 14.sp, color = C.sub)
                                    }
                                }
                            }
                        }
                        item { T("Update the server and every phone together.", Modifier.fillMaxWidth().padding(top = 10.dp), 13.sp, C.sub, align = TextAlign.Center) }
                    }
                    items(s.notes) { n ->
                        Column(Modifier.padding(top = 10.dp)) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                T(n.version, Modifier.semantics { heading() }, 17.sp, weight = FontWeight.SemiBold)
                                T("New", Modifier.clip(CircleShape).background(C.tint).padding(horizontal = 10.dp, vertical = 2.dp), 12.sp, C.blue, FontWeight.SemiBold)
                                T(runCatching { LocalDate.parse(n.date).long() }.getOrDefault(n.date), Modifier.weight(1f), 13.sp, C.sub, align = TextAlign.End)
                            }
                            Card {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
                                    n.lines.forEach { l ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            if (l.kind == '-') T("\u2022", size = 14.sp)
                                            BasicText(marked(l.text), style = TextStyle(color = C.text, fontFamily = Inter, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (l.kind == '#') FontWeight.Bold else FontWeight.Normal))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (s.version.isEmpty()) item {
                        T(when (s.phase) {
                            Updater.Phase.UNREACHABLE -> "GitHub cannot be reached. Check the internet connection."
                            Updater.Phase.CURRENT -> "You have the latest version."
                            else -> "Looking for the update"
                        }, Modifier.fillMaxWidth().padding(40.dp), 15.sp, C.sub, align = TextAlign.Center)
                    }
                }
                // What runs on under the button fades into the page instead of being cut off.
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(Fade).background(Brush.verticalGradient(listOf(C.bg.copy(alpha = 0f), C.bg))))
            }
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                s.error?.let { T(it, Modifier.fillMaxWidth(), 13.sp, C.bad, align = TextAlign.Center) }
                val press = { if (!Updater.press(context)) ask = true }
                when (s.phase) {
                    Updater.Phase.IDLE -> Pill("Download", Modifier.fillMaxWidth(), onClick = press)
                    Updater.Phase.READY -> Pill("Install", Modifier.fillMaxWidth(), onClick = press)
                    Updater.Phase.DOWNLOADING -> Progress("Downloading\u2026 ${s.percent}%", s.percent / 100f)
                    Updater.Phase.INSTALLING -> Progress("Installing\u2026", 1f)
                    Updater.Phase.UNREACHABLE -> Pill("Try again", Modifier.fillMaxWidth(), onClick = press)
                    else -> {}
                }
            }
        }
        TitleBar("Update", nav::back)
    }
    if (ask) Ask("Allow app installs", "Your phone needs your permission to install updates from Attendance Time. Turn on Allow from this source, then come back.", "Settings", "Cancel", { ask = false }) {
        ask = false
        try { context.startActivity(Updater.allow(context)) } catch (_: ActivityNotFoundException) {}
    }
}

/** The button while it works: its fill is the progress bar. */
@Composable
private fun Progress(text: String, part: Float) {
    Box(Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(C.tint), Alignment.Center) {
        T(text, size = 19.sp, color = C.blue, weight = FontWeight.Bold)
        // The same words in white over the filled part.
        Box(Modifier.matchParentSize().drawWithContent { clipRect(right = size.width * part) { this@drawWithContent.drawContent() } }.background(Brush.horizontalGradient(listOf(Color(0xFF14BDF0), Blue))), Alignment.Center) {
            T(text, size = 19.sp, color = Color.White, weight = FontWeight.Bold)
        }
    }
}

/** A changelog line with its **bold** words. */
private fun marked(text: String): AnnotatedString = buildAnnotatedString {
    text.replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace("`", "").split("**").forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
    }
}
