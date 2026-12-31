package app.ironframe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.exp

/**
 * One day's step score, 0 to 100. Early steps count most: 2,000 is 33, 8,000 is 80, 20,000 is 98.
 * So a steady week beats one huge day and six quiet ones.
 */
fun stepScore(steps: Long): Double = 100 * (1 - exp(-steps / 5000.0))

enum class Span(val label: String, val count: Int, val now: String, val unit: ChronoUnit) {
    DAY("Day", 7, "Today", ChronoUnit.DAYS), WEEK("Week", 8, "This week", ChronoUnit.WEEKS), MONTH("Month", 12, "This month", ChronoUnit.MONTHS), YEAR("Year", 4, "This year", ChronoUnit.YEARS);

    fun start(d: LocalDate, first: DayOfWeek): LocalDate = when (this) {
        DAY -> d
        WEEK -> d.with(TemporalAdjusters.previousOrSame(first))
        MONTH -> d.withDayOfMonth(1)
        YEAR -> d.withDayOfYear(1)
    }
    fun step(d: LocalDate, n: Long): LocalDate = when (this) {
        DAY -> d.plusDays(n); WEEK -> d.plusWeeks(n); MONTH -> d.plusMonths(n); YEAR -> d.plusYears(n)
    }
    fun tick(d: LocalDate): String = when (this) {
        DAY -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)
        WEEK -> "${d.monthValue}/${d.dayOfMonth}"
        MONTH -> d.month.getDisplayName(TextStyle.NARROW, Locale.US)
        YEAR -> "${d.year}"
    }
    fun name(d: LocalDate): String = when (this) {
        DAY -> d.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US))
        WEEK -> "Week of " + d.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        MONTH -> d.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
        YEAR -> "${d.year}"
    }
}

data class StepPeriod(
    val start: LocalDate, val steps: Long, val minutes: Long, val average: Long, val score: Double, val best: DayActivity?, val days: Int,
    val burn: Burn, val burnDays: Int, val sleep: Long, val heartLow: Long, val heartAvg: Long,
)

/** Every period since the first record, oldest first, and at least a screenful. Days with nothing recorded are left out of averages. */
fun stepPeriods(days: List<DayEntry>, span: Span, today: LocalDate, first: DayOfWeek): List<StepPeriod> {
    val by = days.filter { !it.date.isAfter(today) }.groupBy { span.start(it.date, first) }
    val last = span.start(today, first)
    val count = maxOf(span.count, by.keys.minOrNull()?.let { span.unit.between(it, last).toInt() + 1 } ?: 0)
    return List(count) { i ->
        val s = span.step(last, (i - count + 1).toLong())
        val entries = by[s].orEmpty()
        val all = entries.map { it.activity }.filter { it.steps > 0 }
        // Today isn't over, so it doesn't pull an average down yet.
        val full = all.filter { it.date != today }.ifEmpty { all }
        fun avg(f: (DayActivity) -> Long) = entries.map { f(it.activity) }.filter { it > 0 }.let { if (it.isEmpty()) 0 else Math.round(it.average()) }
        StepPeriod(
            s, all.sumOf { it.steps }, entries.sumOf { it.activity.exerciseMinutes },
            if (full.isEmpty()) 0 else full.sumOf { it.steps } / full.size, if (full.isEmpty()) 0.0 else full.map { stepScore(it.steps) }.average(),
            all.maxByOrNull { it.steps }, all.size,
            entries.fold(Burn()) { a, e -> a + e.burn }, entries.size, avg { it.sleepMinutes }, avg { it.heartLow }, avg { it.heartAvg },
        )
    }
}

fun Long.grouped(): String = String.format(Locale.US, "%,d", this)

private fun Double.kcal() = Math.round(this).grouped()

@Composable
private fun RowScope.Tile(icon: ImageVector, label: String, note: String, onClick: () -> Unit, value: @Composable () -> Unit) {
    Column(Modifier.weight(1f).fillMaxHeight().tap(onClick = onClick).glass(CardShape).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = C.glow, modifier = Modifier.size(20.dp))
            Text(label, style = T.small, modifier = Modifier.padding(start = 8.dp))
        }
        Box(Modifier.padding(top = 10.dp)) { value() }
        Text(note, style = T.small)
    }
}

/** "3 min ago", from the clock when the pulse was read. */
fun Pulse.ago(now: Instant = Instant.now()): String = Duration.between(at, now).toMinutes().let {
    when { it < 1 -> "just now"; it < 60 -> "$it min ago"; it < 48 * 60 -> "${it / 60} h ago"; else -> "${it / 1440} days ago" }
}

/** Today at a glance on the home screen: always four tiles. */
@Composable
fun ActivityTiles(vm: AppModel) {
    val now = vm.days.lastOrNull { it.date == vm.today } ?: return
    val a = now.activity
    val rest = vm.profile?.birthYear != null
    val go = { vm.goTab(Tab.ACTIVITY) }
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(Ico.steps, "Steps", "Score ${Math.round(stepScore(a.steps))}", go) { Rolling(a.steps.toDouble(), T.title) }
        Tile(Ico.flame, "Calories", if (rest) "burned so far" else "active", go) { Rolling(if (rest) now.burn.total else now.burn.active, T.title) }
    }
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val p = vm.pulse; val s = vm.lastSleep
        Tile(Ico.heart, "Heart rate", p?.ago() ?: "No reading yet", go) { Text(p?.let { "${it.bpm} bpm" } ?: "None", style = T.title) }
        Tile(Ico.moon, "Last sleep", s?.date?.let { if (it == vm.today) "last night" else it.nice(vm.today) } ?: "Nothing recorded yet", go) { Text(s?.let { minutes(it.sleepMinutes) } ?: "None", style = T.title) }
    }
}

/**
 * A row of bars you slide through with your finger, as far back as there is data. The highlight keeps its place and the bars move under it;
 * tapping a bar moves the highlight there. Only the bars on screen exist, so years of days stay light. [back] counts from now.
 */
@Composable
private fun Wheel(count: Int, shown: Int, back: Int, value: (Int) -> Double, tick: (Int) -> String, say: (Int) -> String, onPick: (Int) -> Unit) {
    // Newest is item 0 and the list runs right to left, so older days arriving never shift what is on screen.
    val list = rememberLazyListState(back.coerceAtMost(count - shown))
    var slot by rememberSaveable { mutableIntStateOf(back - back.coerceAtMost(count - shown)) }
    val haptic = LocalHapticFeedback.current
    val edge by remember { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset * 2 > (list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: Int.MAX_VALUE / 2)) 1 else 0 } }
    val pick by rememberUpdatedState(onPick)
    var auto by remember { mutableStateOf(false) }
    LaunchedEffect(count) {
        snapshotFlow { edge }.drop(1).collect { if (list.isScrollInProgress && !auto) { pick((it + slot).coerceIn(0, count - 1)); haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    }
    // A date from the calendar, or "Today", can be anywhere.
    LaunchedEffect(back) {
        if (!list.isScrollInProgress && back != edge + slot) {
            val to = if (back in edge until edge + shown) edge else back.coerceAtMost(count - shown)
            slot = back - to
            if (kotlin.math.abs(edge - to) > 40) list.scrollToItem(to) else if (to != edge) { auto = true; try { list.animateScrollToItem(to) } finally { auto = false } }
        }
    }
    val peak by remember(count, value) { derivedStateOf { list.layoutInfo.visibleItemsInfo.maxOfOrNull { value(it.index) }?.coerceAtLeast(1.0) ?: 1.0 } }
    val top by animateFloatAsState(peak.toFloat(), iosSpring(.45, end = .5f), label = "scale")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth / shown
        LazyRow(
            Modifier.fillMaxWidth(), list, reverseLayout = true,
            flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start),
        ) {
            items(count, key = { it }) { n ->
                val on by animateFloatAsState(if (n == back) 1f else 0f, iosSpring(.25), label = "bar")
                val v = value(n)
                Column(
                    Modifier.width(w).tap { pick(n) }.clearAndSetSemantics {
                        contentDescription = say(n); selected = n == back; onClick { pick(n); true }
                    }, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.fillMaxWidth().height(136.dp).drawBehind {
                        val h = 5.dp.toPx() + (size.height - 5.dp.toPx()) * (v / top).toFloat().coerceIn(0f, 1f); val bw = minOf(size.width * .68f, 34.dp.toPx())
                        drawRoundRect(lerp(C.line, C.glow, on.coerceIn(0f, 1f)), Offset((size.width - bw) / 2, size.height - h), Size(bw, h), CornerRadius(minOf(9.dp.toPx(), h / 2)))
                    })
                    Text(tick(n), style = T.small, color = if (n == back) C.text else C.dim, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
}

@Composable
fun ActivityScreen(vm: AppModel) {
    var span by rememberSaveable { mutableStateOf(Span.DAY) }
    var calories by rememberSaveable { mutableStateOf(false) }
    // Counted back from now, so it stays put when older days arrive.
    var back by rememberSaveable(span) { mutableIntStateOf(0) }
    var calendar by remember { mutableStateOf(false) }
    val periods = vm.periods.getValue(span)
    // Past midnight the day being looked at is one step further back.
    var newest by rememberSaveable(span) { mutableStateOf(periods.last().start) }
    LaunchedEffect(periods.last().start) { val now = periods.last().start; if (back > 0) back += span.unit.between(newest, now).toInt(); newest = now }
    val picked = (periods.size - 1 - back).coerceIn(periods.indices)
    val p = periods[picked]
    val hasRest = vm.profile?.birthYear != null
    fun kcal(x: StepPeriod) = if (hasRest) x.burn.total else x.burn.active
    val value = remember(periods, calories, hasRest) { { i: Int -> periods[i].let { if (calories) kcal(it) else it.steps.toDouble() } } }
    val total = remember(vm.steps) { vm.steps.sumOf { stepScore(it.steps) } }
    val lv = vm.engine.level(total, 1)
    Scroll {
        Header("Activity")
        Row(Modifier.fillMaxWidth().glass(Pill).padding(4.dp).slidingPill(span.ordinal, Span.entries.size) { C.glow }) {
            Span.entries.forEach { s ->
                Box(
                    Modifier.weight(1f).tap(Role.Tab) { span = s }.semantics { selected = span == s }.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(s.label, style = T.strong, color = if (span == s) C.onGlow else C.text, maxLines = 1) }
            }
        }
        if (vm.health != HealthStatus.ON) ActivityPanel(vm)
        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Choice("Steps", !calories) { calories = false }
                Choice("Calories", calories) { calories = true }
                Spacer(Modifier.weight(1f))
                if (back > 0) TextButton({ back = 0 }) { Text(if (span == Span.DAY) "Today" else "Now", style = T.strong) }
            }
            Row(Modifier.padding(top = 10.dp).heightIn(min = 40.dp).then(if (span == Span.DAY) Modifier.clickable(role = Role.Button, onClickLabel = "Pick a date") { calendar = true } else Modifier), verticalAlignment = Alignment.CenterVertically) {
                Text(if (back == 0) span.now else span.name(p.start) + if (span == Span.DAY && p.start.year != vm.today.year) ", ${p.start.year}" else "", style = T.small)
                if (span == Span.DAY) Icon(Icons.Default.DateRange, null, tint = C.glow, modifier = Modifier.padding(start = 6.dp).size(16.dp))
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Rolling(value(picked), T.big)
                    Text(if (!calories) "steps" else if (hasRest) "calories burned (estimate)" else "active calories (estimate)", style = T.small)
                }
                if (!calories) Column(horizontalAlignment = Alignment.End) { Rolling(p.score, T.big, color = C.glow); Text("step score", style = T.small) }
            }
            Spacer(Modifier.height(18.dp))
            key(span) {
                Wheel(periods.size, span.count, periods.size - 1 - picked, { value(periods.size - 1 - it) }, { n ->
                    val i = periods.size - 1 - n; if (span == Span.DAY && n >= 7) "${periods[i].start.monthValue}/${periods[i].start.dayOfMonth}" else span.tick(periods[i].start) }, { n ->
                    val x = periods[periods.size - 1 - n]
                    span.name(x.start) + if (calories) ", ${kcal(x).kcal()} calories" else ", ${x.steps.grouped()} steps, score ${Math.round(x.score)}"
                }) { back = it }
            }
            Column(Modifier.padding(top = 14.dp)) {
                if (calories) {
                    if (hasRest) Line("At rest", p.burn.resting.kcal())
                    Line("Walking", p.burn.walking.kcal())
                    Line("Workouts you logged", p.burn.training.kcal())
                    Line("Exercises from your watch", p.burn.tracked.kcal())
                    if (span != Span.DAY && p.burnDays > 0) Line("Average per day", (kcal(p) / p.burnDays).kcal())
                } else {
                    if (span != Span.DAY) {
                        Line("Average per day", p.average.grouped())
                        Line("Best day", p.best?.let { "${it.steps.grouped()} on ${it.date.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))}" } ?: "None")
                        Line("Days recorded", "${p.days}")
                    }
                    Line("Recorded exercise", minutes(p.minutes))
                }
            }
        }
        if (calories && !hasRest) Panel(onClick = { vm.open(Page.Settings) }) {
            Heading("Add your birth year")
            Text("Then this also counts the calories your body burns at rest, which is most of them.", style = T.small)
        }
        // Stays in place while sliding, so the page doesn't jump on days without data.
        if (vm.health == HealthStatus.ON) Panel {
            Heading(if (span == Span.DAY) "Sleep and heart" else "Sleep and heart, daily average")
            Spacer(Modifier.height(8.dp))
            Line("Sleep", if (p.sleep > 0) minutes(p.sleep) else "None")
            Line("Average heart rate", if (p.heartAvg > 0) "${p.heartAvg} bpm" else "None")
            Line("Lowest heart rate", if (p.heartLow > 0) "${p.heartLow} bpm" else "None")
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Heading("Walking level"); Text("${total.exp()} EXP from steps", style = T.small) }
                Text("${lv.level}", style = T.big, color = C.glow)
            }
            Bar(lv.fraction, C.glow, Modifier.padding(top = 10.dp))
            Text("${(lv.need - lv.into).exp()} EXP to level ${lv.level + 1}", style = T.small, modifier = Modifier.padding(top = 6.dp))
        }
        Text(
            if (calories) "Calories are estimates from your weight, height, steps and sets. When your watch records an exercise, its number is used instead of the guess."
            else "Each day scores 0 to 100 and adds that much EXP. The first steps count most: 2,000 gives 33, 8,000 gives 80 and 20,000 gives 98. Weeks, months and years show your average day, so steady days beat one huge one.",
            style = T.small, modifier = Modifier.padding(horizontal = 8.dp),
        )
        vm.steps.firstOrNull()?.let {
            Text("Recorded since ${it.date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))}. The app keeps every day from here on.", style = T.small, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
    if (calendar) DateDialog(p.start, vm.today, periods.first().start, { calendar = false }) { back = ChronoUnit.DAYS.between(it, vm.today).toInt().coerceIn(periods.indices); calendar = false }
}

@Composable
private fun Line(k: String, v: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(k, style = T.body, color = C.dim, modifier = Modifier.weight(1f)); Text(v, style = T.strong)
}
