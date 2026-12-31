package app.ironframe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Frosted glass over a dark glow. Accents and surfaces follow the picked color; see [Palette]. */
object C {
    private val p get() = Palette.current
    val void get() = p.void
    /** Cards. See-through, so the glow behind tints them. */
    val panel get() = p.glass
    /** Solid, for dialogs. */
    val sheet get() = p.sheet
    val glow get() = p.glow
    val deep get() = p.deep
    val onGlow get() = p.onGlow
    val raised = Color(0x1CFFFFFF)
    val line = Color(0x38FFFFFF)
    val text = Color(0xFFFAFAFC)
    val dim = Color(0xA6FFFFFF)
    val gain = Color(0xFF8FE3B0)
    val fade = Color(0xFFF7AE73)
    val danger = Color(0xFFFF8080)
}

/** Samsung's One UI Sans, read from the phone itself. Samsung doesn't license it for bundling, so other phones use their own system font. */
val AppFont: FontFamily = runCatching {
    val f = java.io.File("/system/fonts/OneUISans-VF.ttf")
    fun face(w: Int) = android.graphics.Typeface.Builder(f).setFontVariationSettings("'wght' $w").build()
    if (!f.canRead() || face(400) == null) FontFamily.Default
    else FontFamily(listOf(400, 500, 600, 700).map { Font(f, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
}.getOrDefault(FontFamily.Default)

object T {
    val hero = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 46.sp, lineHeight = 52.sp, color = C.text)
    val big = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp, color = C.text)
    val title = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, color = C.text)
    val head = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp, color = C.text)
    val num = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp, color = C.text, fontFeatureSettings = "tnum")
    val body = TextStyle(fontFamily = AppFont, fontSize = 16.sp, lineHeight = 22.sp, color = C.text)
    val strong = body.copy(fontWeight = FontWeight.SemiBold)
    val small = TextStyle(fontFamily = AppFont, fontSize = 14.sp, lineHeight = 19.sp, color = C.dim)
}

val CardShape = RoundedCornerShape(26.dp)
val SmallShape = RoundedCornerShape(14.dp)
val Pill = RoundedCornerShape(50)

@Composable
fun IronTheme(content: @Composable () -> Unit) {
    val p = Palette.settled
    MaterialTheme(
        colorScheme = remember(p) { darkColorScheme(
            primary = p.glow, onPrimary = p.onGlow, background = p.void, surface = p.sheet, onSurface = C.text, onBackground = C.text,
            surfaceVariant = C.raised, onSurfaceVariant = C.dim, outline = C.line, surfaceContainerHigh = p.sheet, surfaceContainer = p.sheet,
            surfaceContainerHighest = C.raised, secondaryContainer = C.raised, onSecondaryContainer = C.text, error = C.danger,
        ) },
        typography = Typography(bodyLarge = T.body, bodyMedium = T.body, bodySmall = T.small, titleLarge = T.title, headlineSmall = T.title, labelLarge = T.strong),
    ) {
        CompositionLocalProvider(LocalIndication provides Press(false), LocalContentColor provides C.text) { content() }
    }
}

/** A soft glow in the app's color behind everything. It never moves, so it costs nothing once drawn. */
fun Modifier.wallpaper(): Modifier = drawWithCache {
    val p = Palette.current
    val a = Brush.radialGradient(listOf(p.aura.copy(alpha = .75f), Color.Transparent), Offset(size.width * .1f, size.height * .08f), size.width * 1.1f)
    val b = Brush.radialGradient(listOf(p.aura2.copy(alpha = .6f), Color.Transparent), Offset(size.width * 1.05f, size.height * .62f), size.width * .95f)
    onDrawBehind { drawRect(p.void); drawRect(a); drawRect(b) }
}

/** Keeps clear of a camera cutout or side buttons when the phone is turned. */
@Composable
fun Modifier.sides(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

private val edge = Brush.linearGradient(listOf(Color(0x47FFFFFF), Color(0x12FFFFFF), Color(0x24FFFFFF)))
/** Frosted glass: a tint plus a lit edge. The glow behind is already soft, so cards need no live blur. */
fun Modifier.glass(shape: Shape): Modifier = clip(shape).background(C.panel).border(.7.dp, edge, shape)

/** Space that the tab bar or the phone's own bar covers at the bottom. */
val LocalBottom = compositionLocalOf { 0.dp }

/** A scrolling tab. It runs under the status bar and the floating tab bar. */
@Composable
fun Scroll(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp + LocalBottom.current),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
)

/** A One UI card. An [accent] adds a thin outline for things that need attention. */
@Composable
fun Panel(modifier: Modifier = Modifier, accent: Color? = null, pad: Dp = 20.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier).glass(CardShape).then(if (accent != null) Modifier.border(1.dp, accent.copy(alpha = .6f), CardShape) else Modifier).then(modifier).padding(pad),
        content = content,
    )
}

/** One row of a long list that reads as a single rounded card. */
fun Modifier.listRow(index: Int, count: Int): Modifier {
    val top = if (index == 0) 26.dp else 0.dp
    val bottom = if (index == count - 1) 26.dp else 0.dp
    return fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(C.panel)
}

@Composable
fun MainButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 52.dp).tap(enabled = enabled, onClick = onClick).clip(Pill).background(if (enabled) C.glow else C.raised)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.head, color = if (enabled) C.onGlow else C.dim) }
}

@Composable
fun QuietButton(label: String, modifier: Modifier = Modifier, color: Color = C.glow, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).tap(onClick = onClick).clip(Pill).background(C.raised)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label, style = T.strong, color = color)
    }
}

@Composable
fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val on by animateFloatAsState(if (selected) 1f else 0f, iosSpring(.3), label = "choice")
    Box(
        modifier.heightIn(min = 44.dp).tap(Role.RadioButton, onClick = onClick).semantics { this.selected = selected }.clip(Pill)
            .drawBehind { drawRect(lerp(C.raised, C.glow, on.coerceIn(0f, 1f))) }.padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.strong, color = if (selected) C.onGlow else C.text) }
}

private var androidx.compose.ui.semantics.SemanticsPropertyReceiver.selected: Boolean
    get() = false
    set(v) { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = v }

@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), iosSpring(.6, end = .001f), label = "bar")
    Spacer(modifier.fillMaxWidth().height(height).clip(Pill).background(C.raised).drawBehind {
        val w = size.width * shown
        if (w > 0) drawRoundRect(color, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
    })
}

/** Equal choices with a pill that slides to the picked one. */
fun Modifier.slidingPill(index: Int, count: Int, color: () -> Color): Modifier = composed {
    val at by animateFloatAsState(index.toFloat(), iosSpring(.38, .12, .001f), label = "pill")
    pillAt(count, { at }, color)
}

/** The highlight itself, [at] tabs from the left. */
fun Modifier.pillAt(count: Int, at: () -> Float, color: () -> Color): Modifier =
    drawBehind { val w = size.width / count; drawRoundRect(color(), Offset(w * at(), 0f), Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(size.height / 2)) }

@Composable
fun Title(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = T.title)

/** The tall page header of Samsung's apps, which keeps the first things to tap within thumb reach. */
@Composable
fun Header(text: String, action: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 6.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f).semantics { heading() }, style = T.big)
    action()
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = T.head)

@Composable
fun TopBar(title: String, onBack: () -> Unit, action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Title(title, Modifier.weight(1f).padding(horizontal = 4.dp))
        action()
    }
}

private fun icon(name: String, vararg d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    d.forEach { addPath(PathParser().parsePathString(it).toNodes(), fill = SolidColor(Color.White)) }
}.build()

object Ico {
    val body = icon("body", "M12,2a2.6,2.6 0 1,0 0.01,0z", "M7,8.2h10l1.6,7.2h-1.9l-1.3,-4.6v11.2h-2.6v-6h-1.6v6h-2.6v-11.2l-1.3,4.6h-1.9z")
    val train = icon("train", "M1.5,9.5h2v5h-2z", "M4.5,6.5h3v11h-3z", "M8.5,11h7v2h-7z", "M16.5,6.5h3v11h-3z", "M20.5,9.5h2v5h-2z")
    val status = icon("status", "M3,18h18v2h-18z", "M4,11h3.6v6h-3.6z", "M10.2,4h3.6v13h-3.6z", "M16.4,8h3.6v9h-3.6z")
    val steps = icon("steps", "M8,2.5c1.9,0 3.2,1.9 3.2,4.4 0,2 -.5,3.4 -.9,4.9h-4.4c-.6,-1.5 -1.1,-2.900 -1.1,-4.9 0,-2.500 1.300,-4.400 3.200,-4.400z", "M6.100,13.300h4.100c0,2 -.7,3.200 -2.100,3.200s-2,-1.200 -2,-3.200z", "M16,7c1.900,0 3.200,1.900 3.200,4.400 0,2 -.5,3.400 -1.100,4.900h-4.400c-.4,-1.500 -.9,-2.900 -.9,-4.900 0,-2.500 1.300,-4.400 3.200,-4.400z", "M13.800,17.800h4.100c0,2 -.6,3.200 -2,3.200s-2.100,-1.200 -2.100,-3.200z")
    val flame = icon("flame", "M12.500,2c.6,3.200 -1,4.700 -2.500,6.300 -1.900,2 -3.500,3.900 -3.500,6.700a5.500,5.500 0 0,0 11,0c0,-2.300 -1,-4.300 -2.300,-5.900 -.3,1.200 -.8,2 -1.700,2.500 .5,-3.600 .3,-7 -1,-9.600z")
    val moon = icon("moon", "M20,14.500A8.500,8.500 0 0,1 9.500,4 8.500,8.500 0 1,0 20,14.500z")
    val heart = icon("heart", "M12,20.500l-1.300,-1.200C6,15 3,12.300 3,8.900 3,6.200 5.200,4 7.900,4c1.600,0 3.100,.7 4.100,1.900C13,4.700 14.500,4 16.100,4 18.800,4 21,6.200 21,8.900c0,3.400 -3,6.100 -7.700,10.400z")
}
