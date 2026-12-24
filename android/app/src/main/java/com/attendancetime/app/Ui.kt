package com.attendancetime.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

class Palette(val bg: Color, val card: Color, val text: Color, val sub: Color, val line: Color, val blue: Color, val button: Color, val soft: Color, val chip: Color, val off: Color, val good: Color, val bad: Color, val dark: Boolean)

private val Light = Palette(Color(0xFFF3F3F6), Color.White, Color(0xFF17171A), Color(0xFF606068), Color(0xFFEBEBEF), Color(0xFF1F63E0), Color(0xFF1F63E0), Color(0xFFE4EDFD), Color(0xFFEEEEF2), Color(0xFF8E8E97), Color(0xFF1A7A43), Color(0xFFB3400F), false)
private val Dark = Palette(Color.Black, Color(0xFF1B1B1E), Color(0xFFF4F4F6), Color(0xFFA6A6AE), Color(0xFF2C2C31), Color(0xFF7FA9FF), Color(0xFF2B6BE4), Color(0xFF1F2E4D), Color(0xFF2B2B30), Color(0xFF6D6D76), Color(0xFF6BCB8F), Color(0xFFFF9A70), true)
val LocalPalette = staticCompositionLocalOf { Light }
val C: Palette @Composable get() = LocalPalette.current

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = p.blue, surface = p.card) else lightColorScheme(primary = p.blue, surface = p.card)) {
        CompositionLocalProvider(LocalPalette provides p, LocalContentColor provides p.text, LocalTextStyle provides TextStyle(fontSize = 17.sp, lineHeight = 22.sp), content = content)
    }
}

@Composable
fun T(text: String, modifier: Modifier = Modifier, size: TextUnit = 17.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal, align: TextAlign? = null, lines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.32f, fontWeight = weight, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Head(text: String, modifier: Modifier = Modifier) = T(text, modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).semantics { heading() }, 14.sp, C.sub, FontWeight.SemiBold)

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.card), content = content)

@Composable
fun Line() = Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(1.dp).background(C.line))

@Composable
fun Item(title: String, modifier: Modifier = Modifier, sub: String? = null, min: Dp = 64.dp, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = min).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title)
            if (sub != null) T(sub, Modifier.padding(top = 2.dp), 14.sp, C.sub)
        }
        end()
    }

@Composable
fun Toggle(title: String, sub: String, on: Boolean, set: (Boolean) -> Unit) =
    Item(title, Modifier.toggleable(on, role = Role.Switch, onValueChange = set), sub, 76.dp) {
        val c by animateColorAsState(if (on) C.button else C.off, label = "track")
        val x by animateDpAsState(if (on) 23.dp else 3.dp, label = "knob")
        Box(Modifier.size(46.dp, 26.dp).clip(CircleShape).background(c)) { Box(Modifier.offset(x = x, y = 3.dp).size(20.dp).clip(CircleShape).background(Color.White)) }
    }

@Composable
fun Segments(options: List<String>, chosen: Int, pick: (Int) -> Unit) = Row(Modifier.clip(CircleShape).background(C.chip).padding(3.dp)) {
    options.forEachIndexed { i, t ->
        val on = i == chosen
        Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) (if (C.dark) Color(0xFF4A4A52) else Color.White) else Color.Transparent).selectable(on, role = Role.RadioButton) { pick(i) }.padding(horizontal = 16.dp), Alignment.Center) {
            T(t, size = 15.sp, color = if (on) C.text else C.sub, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, main: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = if (main) C.button else if (C.dark) Color(0xFF3A3A41) else Color(0xFFE1E1E7)
    Box(modifier.height(58.dp).clip(CircleShape).background(if (enabled) bg else if (main) bg.copy(alpha = if (C.dark) 0.4f else 0.42f) else bg.copy(alpha = 0.6f)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp), Alignment.Center) {
        T(text, size = 18.sp, color = if (main) Color.White else if (enabled) C.text else C.sub, weight = FontWeight.SemiBold, align = TextAlign.Center)
    }
}

/** The button that floats over the end of the page. */
@Composable
fun BoxScope.Floating(content: @Composable RowScope.() -> Unit) = Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to C.bg.copy(alpha = 0f), 0.55f to C.bg.copy(alpha = 0.94f), 1f to C.bg))) {
    Row(Modifier.navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 18.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), content = content)
}

enum class Glyph { Back, Plus, Photo, Edit }

@Composable
fun Round(glyph: Glyph, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = C.text
    Box(modifier.size(44.dp).shadow(if (C.dark) 0.dp else 3.dp, CircleShape).clip(CircleShape).background(if (C.dark) Color(0xE62B2B30) else Color(0xE6FFFFFF)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(22.dp).drawBehind {
            val u = size.width / 24
            val p = Path()
            p.glyph(glyph, u)
            drawPath(p, ink, style = Stroke(2 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        })
    }
}

private fun Path.glyph(g: Glyph, u: Float) = when (g) {
    Glyph.Back -> { moveTo(15 * u, 5 * u); lineTo(8 * u, 12 * u); lineTo(15 * u, 19 * u) }
    Glyph.Plus -> { moveTo(12 * u, 5 * u); lineTo(12 * u, 19 * u); moveTo(5 * u, 12 * u); lineTo(19 * u, 12 * u) }
    Glyph.Photo -> {
        addRoundRect(RoundRect(3.5f * u, 4 * u, 20.5f * u, 20 * u, CornerRadius(3.5f * u)))
        addOval(Rect(7.4f * u, 7.9f * u, 10.6f * u, 11.1f * u))
        moveTo(4 * u, 17 * u); lineTo(9 * u, 12.5f * u); lineTo(12.5f * u, 15.5f * u); lineTo(15.5f * u, 13 * u); lineTo(20 * u, 17 * u)
    }
    Glyph.Edit -> { moveTo(4.5f * u, 19.5f * u); lineTo(5.6f * u, 15.2f * u); lineTo(16 * u, 4.8f * u); lineTo(19.2f * u, 8 * u); lineTo(8.8f * u, 18.4f * u); close() }
}

/** Plain icon button inside a list row. */
@Composable
fun Small(glyph: Glyph, label: String, onClick: () -> Unit) {
    val ink = C.blue
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(23.dp).drawBehind { val u = size.width / 24; drawPath(Path().apply { glyph(glyph, u) }, ink, style = Stroke(1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)) })
    }
}

/** Small title bar used on every page but the first. */
@Composable
fun BoxScope.TitleBar(title: String, back: () -> Unit) = Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(0.78f to C.bg, 1f to C.bg.copy(alpha = 0f)))) {
    Box(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Round(Glyph.Back, "Back", onClick = back)
        T(title, Modifier.padding(start = 14.dp).semantics { heading() }, 21.sp, weight = FontWeight.SemiBold, lines = 1)
    }
}

@Composable
fun Field(label: String, value: String, hint: String = "", keyboard: KeyboardOptions = KeyboardOptions.Default, set: (String) -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
    T(label, size = 14.sp, color = C.sub)
    BasicTextField(value, set, Modifier.fillMaxWidth().padding(top = 5.dp).semantics { contentDescription = label }, textStyle = TextStyle(color = C.text, fontSize = 18.sp, lineHeight = 26.sp), singleLine = true, keyboardOptions = keyboard, cursorBrush = SolidColor(C.blue),
        decorationBox = { inner -> Box { if (value.isEmpty() && hint.isNotEmpty()) T(hint, size = 18.sp, color = C.sub.copy(alpha = 0.75f)); inner() } })
}

@Composable
fun Ask(title: String, text: String, yes: String, no: String?, onNo: () -> Unit, onYes: () -> Unit) = Dialog(onNo) {
    Column(Modifier.clip(RoundedCornerShape(32.dp)).background(C.card).padding(24.dp)) {
        T(title, size = 20.sp, weight = FontWeight.SemiBold)
        T(text, Modifier.padding(top = 8.dp, bottom = 20.dp), 16.sp, C.sub)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (no != null) Pill(no, Modifier.weight(1f), main = false, onClick = onNo)
            Pill(yes, Modifier.weight(1f), onClick = onYes)
        }
    }
}

@Composable
fun Initials(name: String, i: Int) {
    val tints = if (C.dark) listOf(0xFF24395F, 0xFF2B4229, 0xFF4D3A22, 0xFF3D2E50, 0xFF22454B) else listOf(0xFFD5E2FB, 0xFFDCEAD9, 0xFFF3E2CF, 0xFFE6DCF2, 0xFFD6E9EC)
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(tints[i % 5])), Alignment.Center) { T(name.split(' ').filter { it.isNotBlank() }.let { w -> listOfNotNull(w.firstOrNull(), w.drop(1).lastOrNull()) }.joinToString("") { it.take(1).uppercase() }, size = 14.sp, weight = FontWeight.SemiBold) }
}
