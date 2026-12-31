package app.ironframe

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val dayFormat = DateTimeFormatter.ofPattern("EEE, MMM d")
private val yearFormat = DateTimeFormatter.ofPattern("MMM d, yyyy")
fun LocalDate.nice(today: LocalDate) = when {
    this == today -> "Today"
    this == today.minusDays(1) -> "Yesterday"
    year == today.year || this > today.minusDays(180) -> format(dayFormat)
    else -> format(yearFormat)
}
fun LocalDate.ago(today: LocalDate): String {
    val d = ChronoUnit.DAYS.between(this, today)
    return when { d <= 0 -> "today"; d == 1L -> "yesterday"; d < 14 -> "$d days ago"; d < 70 -> "${d / 7} weeks ago"; else -> "${d / 30} months ago" }
}

fun Profile.show(s: SetEntry, e: Exercise?): String =
    (if (s.weightKg == 0.0) (if (e?.timed == true) "${s.reps}\u00A0sec" else "${s.reps}\u00A0reps")
    else (if (e?.assisted == true) "${show(-s.weightKg)}\u00A0$unit\u00A0help" else "${show(s.weightKg)}\u00A0$unit") + "\u00A0×\u00A0${s.reps}" + if (e?.timed == true) "\u00A0sec" else "")

@Composable
fun TrainScreen(vm: AppModel) {
    val d = vm.draft
    val p = vm.profile ?: return
    if (d == null) {
        Scroll {
            Header("Train")
            MainButton("Start a workout", Modifier.fillMaxWidth()) { vm.open(Page.Picker) }
            val recent = vm.workouts.asReversed().distinctBy { w -> w.exercises.map { it.exerciseId }.toSet() }.take(4)
            if (recent.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Heading("Repeat a recent one", Modifier.weight(1f))
                    TextButton({ vm.open(Page.History) }) { Text("All workouts", style = T.strong) }
                }
                recent.forEach { w ->
                    Panel(onClick = { w.exercises.forEach { vm.addExercise(it.exerciseId) } }) {
                        Text(w.date.nice(vm.today), style = T.small)
                        Text(w.exercises.map { vm.catalog[it.exerciseId]?.name ?: it.exerciseId }.distinct().joinToString(", "), style = T.body)
                    }
                }
            }
        }
        return
    }
    var discard by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    var incomplete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 36.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(modifier = Modifier.semantics { heading() }, style = T.big, text = if (d.workoutId == 0L) "Workout" else "Edit workout")
                Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { calendar = true }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DateRange, null, tint = C.glow, modifier = Modifier.size(18.dp))
                    Text(d.date.nice(vm.today), style = T.strong, color = C.glow, modifier = Modifier.padding(horizontal = 6.dp))
                }
            }
            TextButton({ if (d.exercises.isEmpty()) vm.discardDraft() else discard = true }) { Text("Discard", style = T.strong, color = C.dim) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(d.exercises, key = { it.exerciseId }) { e -> vm.catalog[e.exerciseId]?.let { ExerciseCard(vm, p, it, e.sets, Modifier.animateItem(iosSpring(.3), iosSpring(.4), iosSpring(.2))) } }
            item(key = "add") { QuietButton("Add exercise", Modifier.fillMaxWidth(), icon = Icons.Default.Add) { vm.open(Page.Picker) } }
        }
        val n = vm.readySets
        MainButton(
            if (n == 0) "Enter a set to finish" else "Finish with $n ${if (n == 1) "set" else "sets"}",
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 10.dp + LocalBottom.current), enabled = n > 0,
        ) { if (vm.brokenSets > 0 || vm.oddSets().isNotEmpty()) incomplete = true else vm.finish() }
    }
    if (discard) Confirm(if (d.workoutId == 0L) "Discard this workout?" else "Discard your edits?",
        if (d.workoutId == 0L) "The sets you typed will be lost." else "The saved workout stays as it was.", "Discard", { discard = false }) { discard = false; vm.discardDraft() }
    if (incomplete) {
        val odd = vm.oddSets(); val broken = vm.brokenSets
        Confirm(
            if (odd.isEmpty()) "Some sets are incomplete" else "Is this right?",
            listOfNotNull(
                odd.takeIf { it.isNotEmpty() }?.joinToString("\n", postfix = "\nThat is far above what we'd expect. A typo here would throw off your scores."),
                "$broken of your sets ${if (broken == 1) "has" else "have"} a missing or invalid number and won't be saved.".takeIf { broken > 0 },
            ).joinToString("\n\n"), "Finish anyway", { incomplete = false },
        ) { incomplete = false; vm.finish() }
    }
    if (calendar) DateDialog(d.date, vm.today, onClose = { calendar = false }) { vm.setDate(it); calendar = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(date: LocalDate, today: LocalDate, first: LocalDate = LocalDate.MIN, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().let { it.isAfter(today) || it.isBefore(first) }
            override fun isSelectableYear(year: Int) = year in first.year..today.year
        },
    )
    DatePickerDialog(onClose, {
        TextButton({ state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } }) { Text("Set date", style = T.strong) }
    }, dismissButton = { TextButton(onClose) { Text("Cancel", style = T.strong) } }) { DatePicker(state) }
}

@Composable
private fun ExerciseCard(vm: AppModel, p: Profile, e: Exercise, sets: List<DraftSet>, modifier: Modifier) {
    val last = vm.lastTime(e.id)
    var losing by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun DraftSet.typed() = weight.isNotBlank() || reps.isNotBlank()
    losing?.let { act -> Confirm("Remove what you typed?", "The numbers in ${e.name} will be lost.", "Remove", { losing = null }) { losing = null; act() } }
    Box(modifier) { Panel(Modifier.animateContentSize(iosSpring(.35))) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Exercise details") { vm.open(Page.ExerciseInfo(e.id)) }) {
                Heading(e.name)
                Text(listOf(e.equipmentLabel, e.ranked.filter { it.value >= .75 }.joinToString(", ") { it.key.label }).filter { it.isNotEmpty() }.joinToString(" · "), style = T.small)
            }
            IconButton({ if (sets.any { it.typed() }) losing = { vm.removeExercise(e.id) } else vm.removeExercise(e.id) }, Modifier.offset(x = 10.dp, y = (-8).dp)) { Icon(Icons.Default.Close, "Remove ${e.name}", tint = C.dim) }
        }
        Column(Modifier.padding(top = 10.dp, bottom = 6.dp).fillMaxWidth().clip(SmallShape).background(C.deep.copy(alpha = .22f)).padding(horizontal = 14.dp, vertical = 11.dp)) {
            if (last == null) Text("First time logging this one.", style = T.small)
            else {
                Text("Last time, ${last.date.ago(vm.today)}", style = T.small)
                Text(last.sets.joinToString("   ") { p.show(it, e) }, style = T.num.copy(fontSize = T.body.fontSize))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Set", style = T.small, modifier = Modifier.width(44.dp), textAlign = TextAlign.Center)
            Text("${p.unit} ${e.weightLabel}".trim(), style = T.small, modifier = Modifier.weight(1.3f), textAlign = TextAlign.Center)
            Text(e.repsLabel, style = T.small, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Spacer(Modifier.width(48.dp))
        }
        sets.forEachIndexed { i, s ->
            val ghost = last?.sets?.let { it.getOrNull(i) ?: it.last() }
            // With no history, the row above is the best guess.
            val above = sets.take(i).lastOrNull { it.reps.isNotBlank() }
            val ghostW = ghost?.let { if (it.weightKg == 0.0) "0" else p.show(if (e.assisted) -it.weightKg else it.weightKg) } ?: above?.weight ?: ""
            val ghostR = ghost?.reps?.toString() ?: above?.reps ?: ""
            SetRow(i, s, ghostW, ghostR, e.repsLabel, ready = vm.parse(e.id, s) != null, optional = e.weightOptional, signed = e.loadType == LoadType.BODYWEIGHT_PLUS && !e.assisted) { n ->
                vm.editSets(e.id) { l -> l.mapIndexed { j, o -> if (j == i) n else o } }
            }
        }
        if (e.loadType == LoadType.BODYWEIGHT_PLUS && !e.assisted && !e.timed) Text("Leave the weight empty for bodyweight only. Use ± if a machine or band helps you.", style = T.small, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({ vm.editSets(e.id) { it + DraftSet() } }) { Text("Add set", style = T.strong) }
            if (sets.size > 1) TextButton({ val drop = { vm.editSets(e.id) { it.dropLast(1) }; Unit }; if (sets.last().typed()) losing = drop else drop() }) { Text("Remove set", style = T.strong, color = C.dim) }
        }
    } }
}

@Composable
private fun SetRow(i: Int, s: DraftSet, ghostW: String, ghostR: String, repsLabel: String, ready: Boolean, optional: Boolean, signed: Boolean, onChange: (DraftSet) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${i + 1}", Modifier.width(44.dp), style = T.num, color = C.dim, textAlign = TextAlign.Center)
        Cell(s.weight, ghostW.ifEmpty { if (optional) "0" else "" }, "Weight for set ${i + 1}", KeyboardType.Decimal, Modifier.weight(1.3f),
            { t -> t.length <= 7 && t.withIndex().all { (n, c) -> c.isDigit() || c in ".," || signed && n == 0 && c == '-' } }) { onChange(s.copy(weight = it)) }
        if (signed) IconButton({ onChange(s.copy(weight = if (s.weight.startsWith("-")) s.weight.drop(1) else "-" + s.weight)) }, Modifier.width(36.dp)) {
            Text("±", style = T.num, color = if (s.weight.startsWith("-")) C.fade else C.dim, modifier = Modifier.semantics { contentDescription = "Switch between added weight and assistance" })
        } else Spacer(Modifier.width(8.dp))
        Cell(s.reps, ghostR, "${repsLabel.replaceFirstChar { it.uppercase() }} for set ${i + 1}", KeyboardType.Number, Modifier.weight(1f), { t -> t.length <= 3 && t.all { it.isDigit() } }) { onChange(s.copy(reps = it)) }
        // One tap repeats last time's numbers for this set.
        IconButton({ onChange(s.copy(weight = s.weight.ifBlank { ghostW }, reps = s.reps.ifBlank { ghostR })) }, enabled = !ready) {
            Icon(Icons.Default.Check, if (ready) "Set ${i + 1} is ready" else "Fill set ${i + 1} from last time", tint = if (ready) C.gain else C.dim.copy(alpha = .7f))
        }
    }
}

@Composable
private fun Cell(value: String, ghost: String, label: String, type: KeyboardType, modifier: Modifier, ok: (String) -> Boolean, onChange: (String) -> Unit) {
    // Text set from outside (one-tap fill, the ± button) puts the cursor at the end.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        field, { n -> if (n.text == field.text) field = n else if (ok(n.text)) { field = n; onChange(n.text) } }, modifier.heightIn(min = 48.dp).semantics { contentDescription = label }, singleLine = true,
        textStyle = T.num.copy(textAlign = TextAlign.Center), cursorBrush = SolidColor(C.glow),
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next),
        decorationBox = { inner ->
            Box(Modifier.heightIn(min = 48.dp).clip(SmallShape).background(C.raised).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                if (value.isEmpty()) Text(ghost, style = T.num, color = C.dim, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)
                inner()
            }
        },
    )
}

// ---- exercise picker ----

@Composable
fun PickerScreen(vm: AppModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<Group?>(null) }
    var gear by rememberSaveable { mutableStateOf<String?>(null) }
    val used = remember(vm.workouts) {
        HashMap<String, Int>().apply { vm.workouts.forEachIndexed { i, w -> w.exercises.forEach { put(it.exerciseId, i) } } }
    }
    val found = remember(query, group, gear, used) {
        vm.catalog.exercises.filter { (group == null || it.group == group) && (gear == null || it.equipment == gear) && it.matches(query) }
            .sortedWith(compareByDescending<Exercise> { used[it.id] ?: -1 }.thenByDescending { it.isCalled(query) }.thenByDescending { query.isNotBlank() && it.evidence == "strong" }.thenBy { it.name })
    }
    val gears = remember { vm.catalog.exercises.groupBy { it.equipment }.entries.sortedByDescending { it.value.size }.map { it.key to it.value[0].equipmentLabel } }
    Column(Modifier.fillMaxSize()) {
        TopBar("Add exercise", vm::back)
        TextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Search, like squat or d bar row", color = C.dim) },
            leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = Pill, colors = fieldColors(), textStyle = T.body,
            trailingIcon = if (query.isEmpty()) null else ({ IconButton({ query = "" }) { Icon(Icons.Default.Close, "Clear search") } }),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("All", group == null) { group = null }
            Group.entries.forEach { g -> Choice(g.label, group == g) { group = if (group == g) null else g } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Any equipment", gear == null) { gear = null }
            gears.forEach { (id, l) -> Choice(l, gear == id) { gear = if (gear == id) null else id } }
        }
        // A new search always starts at its best match instead of keeping the old scroll position.
        key(query, group, gear) { LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp + LocalBottom.current)) {
            if (found.isEmpty()) item { Text("No exercise matches. Try fewer words or clear the filters.", style = T.body, color = C.dim, modifier = Modifier.padding(vertical = 24.dp)) }
            itemsIndexed(found, key = { _, it -> it.id }) { i, e ->
                val added = vm.draft?.exercises?.any { it.exerciseId == e.id } == true
                Row(
                    Modifier.listRow(i, found.size).clickable(role = Role.Button) { if (!added) vm.addExercise(e.id); vm.goTab(Tab.TRAIN) }.padding(start = 20.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = T.strong)
                        Text(e.equipmentLabel + " · " + e.ranked.take(3).joinToString(", ") { it.key.label }, style = T.small)
                        if (added) Text("Already in this workout", style = T.small, color = C.gain)
                    }
                    IconButton({ vm.open(Page.ExerciseInfo(e.id)) }) { Icon(Icons.Default.Info, "About ${e.name}", tint = C.dim) }
                }
            }
        } }
    }
}
