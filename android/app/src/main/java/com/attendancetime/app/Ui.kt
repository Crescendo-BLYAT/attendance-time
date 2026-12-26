package com.attendancetime.app

import androidx.compose.ui.graphics.Shape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

class Palette(
    val bg: Color, val card: Color, val edge: Color, val text: Color, val sub: Color, val line: Color,
    /** Links and anything that can be tapped as text. */
    val blue: Color,
    /** Small tinted buttons. */
    val soft: Color,
    /** Behind segmented switches and empty pictures. */
    val chip: Color, val picked: Color,
    /** The quieter of two big buttons, and buttons that can't be used yet. */
    val quiet: Color, val off: Color, val dash: Color, val tint: Color, val onTint: Color, val good: Color, val bad: Color, val dark: Boolean)

private val Light = Palette(Color(0xFFF4F4FB), Color.White, Color.Transparent, Color(0xFF14141C), Color(0xFF5F606E), Color(0xFFE9E9F1), Color(0xFF0A74B8), Color(0xFFE6EFFC), Color(0xFFE9E9F3), Color.White, Color(0xFFE3E4EF), Color(0xFFB4B5C4), Color(0xFFB9BACE), Color(0xFFE2EEFB), Color(0xFF14425F), Color(0xFF1A7A43), Color(0xFFB0430C), false)
private val Dark = Palette(Color.Black, Color(0xFF18181D), Color(0xFF292930), Color(0xFFF5F5F8), Color(0xFFA5A6B3), Color(0xFF2A2A32), Color(0xFF43B9F7), Color(0xFF1E2230), Color(0xFF26262E), Color(0xFF474853), Color(0xFF2B2B34), Color(0xFF5A5B68), Color(0xFF4B4D60), Color(0xFF1D3040), Color(0xFFC5E6FB), Color(0xFF5FD68C), Color(0xFFFFA06B), true)
val LocalPalette = staticCompositionLocalOf { Light }
val C: Palette @Composable get() = LocalPalette.current

// The neon colours of the logo, the same in light and dark.
val Green = Color(0xFF2FD072)
val Orange = Color(0xFFFF8A3C)
val Cyan = Color(0xFF4FDCFF)
val Blue = Color(0xFF2866FF)
private val MainFill = Brush.horizontalGradient(listOf(Color(0xFF14BDF0), Blue))
val BlueFill = Brush.linearGradient(listOf(Color(0xFF19CDF2), Color(0xFF2A72FF)))
val OrangeFill = Brush.linearGradient(listOf(Color(0xFFFF9340), Color(0xFFFF5079)))

@OptIn(ExperimentalTextApi::class)
val Inter = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { Font(R.font.inter, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) })

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = p.blue, surface = p.card) else lightColorScheme(primary = p.blue, surface = p.card)) {
        CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.text, LocalTextStyle provides TextStyle(fontFamily = Inter, fontSize = 16.sp, lineHeight = 22.sp), content = content)
    }
}

@Composable
fun T(text: String, modifier: Modifier = Modifier, size: TextUnit = 16.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal, align: TextAlign? = null, lines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = weight, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)

/** A typed name inside a sentence, cut where it would take over the sentence. On its own line, use `lines = 1`. */
fun short(name: String, max: Int = 30) = if (name.length <= max) name else name.take(max - 1).trimEnd() + "\u2026"

/** Heading above a card, with room for a count or a small button at its end. */
@Composable
fun Head(text: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) = Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp).padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    T(text, Modifier.weight(1f).semantics { heading() }, 17.sp, weight = FontWeight.SemiBold)
    end()
}

val CardShape = RoundedCornerShape(24.dp)

@Composable
fun Card(modifier: Modifier = Modifier, shape: Shape = CardShape, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().shadow(if (C.dark) 0.dp else 5.dp, shape, ambientColor = Color(0x66282C5A), spotColor = Color(0x66282C5A)).clip(shape).background(C.card).border(1.dp, C.edge, shape), content = content)

/** One row of a card that is too long to draw in one piece. */
@Composable
fun Rows(i: Int, n: Int, content: @Composable () -> Unit) {
    val first = i == 0; val last = i == n - 1; val edge = C.edge
    val top = if (first) 24.dp else 0.dp; val end = if (last) 24.dp else 0.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, end, end)).background(C.card).drawBehind {
        // The outline runs past the row where the card goes on.
        val h = 0.5.dp.toPx(); val r = 24.dp.toPx(); val y = if (first) h else -2 * r
        drawRoundRect(edge, Offset(h, y), Size(size.width - 2 * h, (if (last) size.height - h else size.height + 2 * r) - y), CornerRadius(r - h), Stroke(2 * h))
    }) { if (!first) Line(); content() }
}

@Composable
fun Line() = Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(C.line))

@Composable
fun Item(title: String, modifier: Modifier = Modifier, sub: String? = null, min: Dp = 56.dp, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = min).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title)
            if (sub != null) T(sub, Modifier.padding(top = 2.dp), 14.sp, C.sub)
        }
        end()
    }

/** The coloured square with a white picture in it. */
@Composable
fun Tile(glyph: Glyph, fill: Brush = BlueFill, size: Dp = 50.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(fill), Alignment.Center) { Draw(glyph, size * 0.56f, Color.White) }

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

/** A tile, a bold title and up to two lines under it. */
@Composable
fun Feature(glyph: Glyph, title: String, sub: String, modifier: Modifier = Modifier, more: String? = null, dot: Color? = null, fill: Brush = BlueFill, titleLines: Int = Int.MAX_VALUE, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Tile(glyph, fill)
        Column(Modifier.weight(1f)) {
            T(title, size = 17.sp, weight = FontWeight.SemiBold, lines = titleLines)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { if (dot != null) Dot(dot); T(sub, size = 14.sp, color = C.sub) }
            if (more != null) T(more, size = 13.sp, color = C.sub)
        }
        end()
    }

@Composable
fun Toggle(glyph: Glyph, title: String, sub: String, on: Boolean, set: (Boolean) -> Unit) =
    Feature(glyph, title, sub, Modifier.toggleable(on, role = Role.Switch, onValueChange = set), fill = OrangeFill) {
        val c by animateColorAsState(if (on) Green else C.off, label = "track")
        val x by animateDpAsState(if (on) 27.dp else 3.dp, label = "knob")
        Box(Modifier.size(54.dp, 30.dp).clip(CircleShape).background(c)) { Box(Modifier.offset(x = x, y = 3.dp).size(24.dp).clip(CircleShape).background(Color.White)) }
    }

/** A line of a card that leads to another page. */
@Composable
fun LinkRow(text: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 54.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    T(text, color = C.blue, weight = FontWeight.SemiBold)
    Draw(Glyph.Next, 20.dp, C.blue, 2.2f)
}

/** The dashed box that adds one more. */
@Composable
fun Dashed(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dash = C.dash
    Row(modifier.fillMaxWidth().height(54.dp).clip(CardShape).clickable(role = Role.Button, onClick = onClick).drawBehind {
        val w = 1.5.dp.toPx()
        drawRoundRect(dash, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(24.dp.toPx()), Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
    }, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Draw(Glyph.Plus, 18.dp, C.blue, 2.4f)
        T(text, color = C.blue, weight = FontWeight.SemiBold)
    }
}

/** Small tinted button. It is taller to the finger than to the eye. */
@Composable
fun Chip(text: String, glyph: Glyph? = null, label: String = text, onClick: () -> Unit) = Box(Modifier.height(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
    Row(Modifier.height(30.dp).clip(CircleShape).background(C.soft).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (glyph != null) Draw(glyph, 15.dp, C.blue, 2.2f)
        T(text, size = 14.sp, color = C.blue, weight = FontWeight.SemiBold)
    }
}

@Composable
fun Segments(options: List<String>, chosen: Int, pick: (Int) -> Unit) = Row(Modifier.clip(CircleShape).background(C.chip).padding(3.dp)) {
    options.forEachIndexed { i, t ->
        val on = i == chosen
        Box(Modifier.height(42.dp).clip(CircleShape).background(if (on) C.picked else Color.Transparent).selectable(on, role = Role.RadioButton) { pick(i) }.padding(horizontal = 16.dp), Alignment.Center) {
            T(t, size = 14.sp, color = if (on) C.text else C.sub, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, main: Boolean = true, enabled: Boolean = true, glyph: Glyph? = null, onClick: () -> Unit) {
    val ink = if (!enabled) C.sub else if (main) Color.White else C.text
    Row(modifier.defaultMinSize(minHeight = 56.dp).clip(CircleShape).then(if (main && enabled) Modifier.background(MainFill) else Modifier.background(C.quiet)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (glyph != null && enabled) Draw(glyph, 24.dp, ink, 2.1f)
        T(text, size = 19.sp, color = ink, weight = FontWeight.Bold, align = TextAlign.Center)
    }
}

/** The button that floats over the end of the page. */
@Composable
fun BoxScope.Floating(content: @Composable RowScope.() -> Unit) = Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to C.bg.copy(alpha = 0f), 0.55f to C.bg.copy(alpha = 0.94f), 1f to C.bg))) {
    Row(Modifier.navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 18.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), content = content)
}

/** Line drawings on a 24 by 24 grid. */
enum class Glyph(d: String) {
    Back("M15 5l-7 7 7 7"),
    Next("M9 5l7 7-7 7"),
    Down("M5 9l7 7 7-7"),
    Plus("M12 5v14M5 12h14"),
    Check("M5 12.5l4.5 4.5L19 7.5"),
    Photo("M7 4h10a3.5 3.5 0 0 1 3.5 3.500v9a3.5 3.5 0 0 1-3.5 3.500H7a3.5 3.5 0 0 1-3.5-3.500v-9A3.5 3.5 0 0 1 7 4zM7.4 9.500a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0M4 17l5-4.5 3.5 3 3-2.5 4.5 4"),
    Edit("M4.5 19.500l1.1-4.300L16 4.8 19.2 8 8.8 18.400z"),
    Camera("M4 8.500A2.5 2.5 0 0 1 6.5 6h1.700l1.3-2h5l1.3 2h1.700A2.5 2.5 0 0 1 20 8.500v8a2.5 2.5 0 0 1-2.5 2.500h-11A2.5 2.5 0 0 1 4 16.500zM8.6 12.300a3.4 3.4 0 1 0 6.8 0a3.4 3.4 0 1 0-6.8 0"),
    Calendar("M7 5.500h10a3 3 0 0 1 3 3V17a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V8.500a3 3 0 0 1 3-3zM4 10.500h16M8.5 3.500v4M15.5 3.500v4"),
    People("M5.7 8.500a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0-6.6 0M3 19c.4-3.6 2.8-5.5 6-5.500s5.6 1.9 6 5.500M15.5 5.500a3.2 3.2 0 0 1 0 6M17.5 14c2 .7 3.2 2.4 3.5 5"),
    Clock("M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0M12 7.500V12l3 2"),
    Sound("M4.5 9.500v5h3l4.5 4v-13l-4.5 4zM15.5 9a4.2 4.2 0 0 1 0 6M18 6.500a8 8 0 0 1 0 11"),
    Computer("M6.5 5.500h11A1.5 1.5 0 0 1 19 7v6.500a1.5 1.5 0 0 1-1.5 1.500h-11A1.5 1.5 0 0 1 5 13.500V7a1.5 1.5 0 0 1 1.5-1.500zM2.5 18.500h19"),
    Sheet("M6.5 4.500h11A2.5 2.5 0 0 1 20 7v10a2.5 2.5 0 0 1-2.5 2.500h-11A2.5 2.5 0 0 1 4 17V7a2.5 2.5 0 0 1 2.5-2.500zM4 9.500h16M4 14.500h16M10 9.500v10"),
    Share("M12 15V4M8 7.500L12 3.500l4 4M6 12v6.500h12V12"),
    Save("M12 4v11M8 11.500l4 4 4-4M5 20h14"),
    Heart("M12 20.500S3.5 15.500 3.5 9.300A4.6 4.6 0 0 1 12 6.700a4.6 4.6 0 0 1 8.5 2.600C20.5 15.500 12 20.500 12 20.500z"),
    Cake("M5 20v-7a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v7M3.5 20h17M5 15.500c1.2 1.3 2.4 1.3 3.5 0s2.4-1.3 3.5 0 2.4 1.3 3.5 0 2.4-1.3 3.500 0M12 11V8M12 5.500V4.500"),
    Roll("M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2M9 3.500h6v3H9zM8.5 14l2.5 2.500 4.500-5"),
    Link("M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.700l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.700l1-1");

    val path by lazy { PathParser().parsePathString(d).toPath() }
}

@Composable
fun Draw(glyph: Glyph, size: Dp, ink: Color, width: Float = 1.9f) =
    Box(Modifier.size(size).drawBehind { scale(this.size.width / 24, Offset.Zero) { drawPath(glyph.path, ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)) } })

/** Plain icon button. */
@Composable
fun Small(glyph: Glyph, label: String, ink: Color = C.blue, modifier: Modifier = Modifier, size: Dp = 22.dp, onClick: () -> Unit) =
    Box(modifier.size(if (size > 22.dp) 48.dp else 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Draw(glyph, size, ink, if (size > 22.dp) 2.2f else 1.9f) }

private fun line(d: String) = PathParser().parsePathString(d).toPath()
private val ring by lazy { line("M17 3a15 15 0 1 0 .01 0z") }
private val hours by lazy { line("M17 6.500v1.500M17 28v1.500M5.500 18h1.500M27 18h1.500") }
private val cup by lazy { line("M11.5 16.500h10v3.500a5 5 0 0 1-10 0zM21.5 17.500h.7a2 2 0 0 1 0 4h-.9") }
private val steam by lazy { line("M14.700 13.800c-1.300-1.400 1.300-2.200 0-3.600M18.300 13.800c-1.300-1.400 1.300-2.200 0-3.600") }

/** The clock and cup from the logo, small enough for the title. */
@Composable
fun Cup() {
    val dark = C.dark
    val ink = C.text
    Box(Modifier.size(34.dp, 36.dp).drawBehind {
        scale(size.width / 34, Offset.Zero) {
            fun pen(w: Float) = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val warm = Color(if (dark) 0xFFFFA24A else 0xFFD9730F)
            drawPath(ring, Color(if (dark) 0xFF35D3F5 else 0xFF17809C), style = pen(2.1f))
            drawPath(hours, warm, style = pen(1.6f))
            drawPath(steam, warm, style = pen(1.5f))
            drawPath(cup, ink, style = pen(1.9f))
        }
    })
}

/** Title bar used on every page but the first. */
@Composable
fun BoxScope.TitleBar(title: String, back: (() -> Unit)?) = Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(C.bg)) {
    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) Small(Glyph.Back, "Back", C.text, size = 24.dp, onClick = back) else Spacer(Modifier.size(48.dp))
        T(title, Modifier.weight(1f).padding(end = 48.dp).semantics { heading() }, 20.sp, weight = FontWeight.Bold, align = TextAlign.Center, lines = 1)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
}

/** Where a page starts under its title bar. */
val PageTop = 72.dp

@Composable
fun Field(label: String, value: String, hint: String = "", keyboard: KeyboardOptions = KeyboardOptions.Default, set: (String) -> Unit) = Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    T(label)
    BasicTextField(value, set, Modifier.weight(1f).semantics { contentDescription = label }, textStyle = TextStyle(color = C.blue, fontFamily = Inter, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End), singleLine = true, keyboardOptions = keyboard, cursorBrush = SolidColor(C.blue),
        decorationBox = { inner -> Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), Alignment.CenterEnd) { if (value.isEmpty() && hint.isNotEmpty()) T(hint, color = C.sub, weight = FontWeight.Medium, lines = 1); inner() } })
}

@Composable
fun Ask(title: String, text: String, yes: String, no: String?, onNo: () -> Unit, onYes: () -> Unit) = Dialog(onNo) {
    Column(Modifier.clip(RoundedCornerShape(28.dp)).background(C.card).border(1.dp, C.edge, RoundedCornerShape(28.dp)).padding(22.dp)) {
        T(title, size = 20.sp, weight = FontWeight.Bold)
        T(text, Modifier.padding(top = 8.dp, bottom = 20.dp), 15.sp, C.sub)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (no != null) Pill(no, Modifier.weight(1f), main = false, onClick = onNo)
            Pill(yes, Modifier.weight(1f), onClick = onYes)
        }
    }
}

/** The square beside a name: initials, or a question mark for someone unknown. */
@Composable
fun Initials(p: Person) = Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).then(if (p.unknown) Modifier.background(OrangeFill) else Modifier.background(C.tint)), Alignment.Center) {
    if (p.unknown) T("?", size = 19.sp, color = Color.White, weight = FontWeight.Bold)
    else T(p.name.split(' ').filter { it.isNotBlank() }.let { w -> listOfNotNull(w.firstOrNull(), w.drop(1).lastOrNull()) }.joinToString("") { it.take(1).uppercase() }, size = 14.sp, color = C.onTint, weight = FontWeight.Bold)
}
