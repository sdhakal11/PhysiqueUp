package app.ironframe

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp

/** Reports where the finger is, 0..1 each way. An up or down swipe that starts away from the [knob] still scrolls the page. */
private fun Modifier.track(knob: () -> Offset, onMove: (Offset) -> Unit, onDone: () -> Unit) = pointerInput(Unit) {
    fun at(o: Offset) = Offset((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
    awaitEachGesture {
        val d = awaitFirstDown()
        val k = knob().let { Offset(it.x * size.width, it.y * size.height) }
        if ((d.position - k).getDistance() < 32.dp.toPx()) d.consume()
        else {
            val moved = awaitTouchSlopOrCancellation(d.id) { c, by -> if (kotlin.math.abs(by.x) > kotlin.math.abs(by.y)) c.consume() }
            if (moved == null) { val tapped = currentEvent.changes.all { it.changedToUpIgnoreConsumed() && !it.isConsumed }; if (tapped) { onMove(at(d.position)); onDone() }; return@awaitEachGesture }
            onMove(at(moved.position))
        }
        drag(d.id) { it.consume(); onMove(at(it.position)) }
        onDone()
    }
}

private fun DrawScope.knob(at: Offset, c: Color) {
    val r = 12.dp.toPx()
    drawCircle(Color.Black.copy(alpha = .35f), r + 1.5.dp.toPx(), at)
    drawCircle(c, r, at); drawCircle(Color.White, r, at, style = Stroke(3.dp.toPx()))
}

private fun hsvOf(c: Color) = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }

/** Ready-made colors, a strength and brightness square, and a hue bar. [name] tells screen readers which color this is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Mixer(name: String, start: Color, onColor: (Color, Boolean) -> Unit) {
    var hsv by remember { mutableStateOf(hsvOf(start)) }
    val send by rememberUpdatedState(onColor)
    fun move(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) { hsv = floatArrayOf(h, s, v); send(Color.hsv(h, s, v), false) }
    fun save() = send(Color.hsv(hsv[0], hsv[1], hsv[2]), true)
    val now = Color.hsv(hsv[0], hsv[1], hsv[2])
    FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 5) {
        Palette.PRESETS.forEach { (label, c) ->
            val on = now.toArgb() == c.toArgb()
            Box(
                Modifier.size(48.dp).tap(Role.RadioButton) { hsv = hsvOf(c); send(c, true) }
                    .semantics { contentDescription = if (name == "Color") label else "$name $label"; selected = on }.padding(4.dp).border(2.5.dp, if (on) C.text else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape).background(c),
            )
        }
    }
    Text("Or mix your own", style = T.small, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    val pure = Color.hsv(hsv[0], 1f, 1f)
    Canvas(
        Modifier.fillMaxWidth().height(170.dp).track({ Offset(hsv[1], 1 - hsv[2]) }, { move(s = it.x, v = 1 - it.y) }, ::save)
            .semantics { contentDescription = "$name strength and brightness"; progressBarRangeInfo = ProgressBarRangeInfo(hsv[1], 0f..1f); setProgress { move(s = it); save(); true }
                customActions = listOf("Brighter" to .1f, "Darker" to -.1f).map { (l, d) -> CustomAccessibilityAction(l) { move(v = (hsv[2] + d).coerceIn(0f, 1f)); save(); true } } },
    ) {
        val r = CornerRadius(18.dp.toPx())
        drawRoundRect(Brush.horizontalGradient(listOf(Color.White, pure)), cornerRadius = r)
        drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), cornerRadius = r)
        knob(Offset(size.width * hsv[1], size.height * (1 - hsv[2])), Color.hsv(hsv[0], hsv[1], hsv[2]))
    }
    Canvas(
        Modifier.fillMaxWidth().padding(top = 14.dp).height(34.dp).track({ Offset(hsv[0] / 360, .5f) }, { move(h = it.x * 360) }, ::save)
            .semantics { contentDescription = "$name hue"; progressBarRangeInfo = ProgressBarRangeInfo(hsv[0], 0f..360f); setProgress { move(h = it); save(); true } },
    ) {
        drawRoundRect(Brush.horizontalGradient(List(13) { Color.hsv(it * 30f % 360, 1f, 1f) }), cornerRadius = CornerRadius(size.height / 2))
        knob(Offset((size.width * hsv[0] / 360).coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2), pure)
    }
}

/** The whole app changes while you drag. */
@Composable
fun ColorPanel(vm: AppModel) = Panel {
    Heading("App color")
    Text("The glass, buttons and suggested body colors follow it.", style = T.small)
    Mixer("Color", Palette.current.seed, vm::color)
    Text("Very dark picks are lifted a little so text stays readable.", style = T.small, modifier = Modifier.padding(top = 10.dp))
}

/** The body model's own two colors, with pairs that suit the app color. */
@Composable
fun BodyColorPanel(vm: AppModel) = Panel {
    val now = BodyColors.current
    Heading("Body model colors")
    Text("A muscle starts at the darkest shade of X, becomes X halfway, and turns into Y when it's maxed out.", style = T.small)
    RampPreview(vm.body, Modifier.padding(top = 14.dp))
    var taps by remember { mutableIntStateOf(0) }
    Text("Goes with your app color", style = T.small, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
    Palette.current.pairs.withIndex().chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (i, pair) ->
                val (name, colors) = pair; val on = colors == now
                Column(
                    // The first pair keeps following the app color, the others stay as picked.
                    Modifier.weight(1f).tap(Role.RadioButton) { taps++; vm.bodyColors(if (i == 0) null else colors, true) }.semantics { selected = on }.padding(vertical = 5.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(36.dp).border(2.5.dp, if (on) C.text else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape)
                        .background(Brush.horizontalGradient(List(21) { colors.ramp[it * 5] })))
                    Text(name, style = T.small, color = if (on) C.text else C.dim, modifier = Modifier.padding(start = 6.dp, top = 3.dp))
                }
            }
        }
    }
    Text("Or pick your own", style = T.small, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(Triple("X", "Halfway", now.x), Triple("Y", "Maxed out", now.y)).forEach { (name, at, c) ->
            val on = open == name
            Row(
                Modifier.weight(1f).tap { open = if (on) null else name }.semantics { selected = on; contentDescription = "Color $name, $at" }
                    .clip(SmallShape).background(C.panel).border(1.5.dp, if (on) C.glow else Color.Transparent, SmallShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(c))
                Column { Text("Color $name", style = T.strong); Text(at, style = T.small) }
            }
        }
    }
    open?.let { which ->
        // Picking a pair or another app color moves the knobs too. Dragging must not restart the mixer.
        key(which, taps, Palette.settled.seed) {
            Mixer("Color $which", if (which == "X") now.x else now.y) { c, save ->
                val n = BodyColors.current.let { if (which == "X") BodyColors(c, it.y) else BodyColors(it.x, c) }
                vm.bodyColors(n, save)
            }
        }
        Text("Very dark picks are lifted a little so the muscles stay visible.", style = T.small, modifier = Modifier.padding(top = 10.dp))
    }
}
