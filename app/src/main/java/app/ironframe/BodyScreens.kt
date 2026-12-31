package app.ironframe

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.util.Locale

fun Double.exp(): String = String.format(Locale.US, "%,d", Math.round(this))
fun Double.pct(): String = String.format(Locale.US, "%.1f", this)

@Composable
fun BodyScreen(vm: AppModel) {
    var picked by rememberSaveable { mutableStateOf<Muscle?>(null) }
    val pr = vm.progress
    Scroll {
        Header("PhysiqueUp") { IconButton({ vm.open(Page.Settings) }) { Icon(Icons.Default.Settings, "Settings", tint = C.text) } }
        Panel(pad = 0.dp) {
            Column(Modifier.background(Brush.radialGradient(listOf(C.deep.copy(alpha = .30f), androidx.compose.ui.graphics.Color.Transparent))).padding(20.dp).animateContentSize(iosSpring(.4))) {
                BodyFigures(vm.body, { pr[it].condition }, selected = picked) { picked = if (it == picked) null else it }
                RampLegend(Modifier.padding(top = 12.dp))
                val m = picked
                if (m == null) Text(
                    if (vm.workouts.isEmpty()) "Log your first workout and the muscles you train start to change color." else "Tap a muscle to see its progress.",
                    style = T.small, modifier = Modifier.padding(top = 14.dp),
                ) else Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(SmallShape).background(C.void.copy(alpha = .35f)).clickable(role = Role.Button) { vm.open(Page.MuscleInfo(m)) }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Heading(m.label); Text(m.where, style = T.small) }
                        Text("${pr[m].exp.exp()} EXP", style = T.num, color = C.glow)
                    }
                    ConditionLine(vm, m, Modifier.padding(top = 10.dp))
                    Text("See the best exercises for it", style = T.strong, color = C.glow, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        MainButton(if (vm.draft == null) "Start a workout" else "Continue your workout", Modifier.fillMaxWidth()) {
            if (vm.draft == null) { vm.goTab(Tab.TRAIN); vm.open(Page.Picker) } else vm.goTab(Tab.TRAIN)
        }
        ActivityPanel(vm)
        FadingNote(vm)
    }
}

@Composable
private fun FadingNote(vm: AppModel) {
    val fading = Muscle.entries.filter { vm.progress[it].fading }
    if (fading.isNotEmpty()) Panel(accent = C.fade) {
        Heading("Fading from missed training")
        Text(fading.joinToString(", ") { it.label }, style = T.body, modifier = Modifier.padding(top = 4.dp))
        Text("Train them again and the color comes back faster than it took to build.", style = T.small, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun ConditionLine(vm: AppModel, m: Muscle, modifier: Modifier = Modifier) {
    val s = vm.progress[m]
    Column(modifier) {
        Bar((s.condition / 100).toFloat(), Ramp.at(s.condition))
        FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Condition ${s.condition.pct()} of 100", style = T.small, modifier = Modifier.padding(end = 10.dp))
            Text(
                s.lastTrained?.let { if (s.fading) "Fading, trained ${it.ago(vm.today)}" else "Trained ${it.ago(vm.today)}" } ?: "Not trained yet",
                style = T.small, color = if (s.fading) C.fade else C.dim,
            )
        }
    }
}

// ---- status window ----

@Composable
fun StatusScreen(vm: AppModel) {
    val p = vm.profile ?: return
    val pr = vm.progress
    val total = vm.engine.level(pr.totalExp, Muscle.entries.size)
    Scroll {
        Header("Status") { IconButton({ vm.open(Page.Settings) }) { Icon(Icons.Default.Settings, "Settings", tint = C.text) } }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Level", style = T.small)
                    Text("${total.level}", style = T.hero)
                    Text("${pr.totalExp.exp()} EXP", style = T.num, color = C.glow)
                    Spacer(Modifier.height(12.dp))
                    Stat("Height", if (p.imperialHeight) Math.round(p.heightCm / 2.54).let { "${it / 12} ft ${it % 12} in" } else "${trimNumber(p.heightCm)} cm")
                    Stat("Weight", "${trimNumber(Math.round((vm.bodyWeight?.kg ?: 0.0) * (if (p.useLb) LB_PER_KG else 1.0) * 10) / 10.0)} ${p.unit}")
                    Stat("Workouts", "${vm.workouts.size}")
                }
                BodyFigures(vm.body, { pr[it].condition }, Modifier.weight(1.35f), labels = false) { it?.let { m -> vm.open(Page.MuscleInfo(m)) } }
            }
            Bar(total.fraction, C.glow, Modifier.padding(top = 14.dp))
            Text("${(total.need - total.into).exp()} EXP to level ${total.level + 1}", style = T.small, modifier = Modifier.padding(top = 6.dp))
        }
        Group.entries.forEach { GroupPanel(vm, it) }
        QuietButton("All workouts", Modifier.fillMaxWidth()) { vm.open(Page.History) }
    }
}

@Composable
private fun Stat(k: String, v: String) = FlowRow(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(k, style = T.small); Text(v, style = T.small, color = C.text)
}

@Composable
private fun GroupPanel(vm: AppModel, g: Group) {
    var open by rememberSaveable(g) { mutableStateOf(false) }
    val exp = vm.progress.exp(g)
    val lv = vm.engine.level(exp, g.muscles.size)
    val turn by animateFloatAsState(if (open) 180f else 0f, iosSpring(.4), label = "turn")
    Panel(pad = 0.dp) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.semantics { stateDescription = if (open) "Expanded" else "Collapsed" }.padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Heading(g.label); Text("Level ${lv.level}", style = T.small) }
                Text(exp.exp(), style = T.title, color = C.glow)
                Text(" EXP", style = T.small)
                Icon(Icons.Default.KeyboardArrowDown, null, tint = C.dim, modifier = Modifier.padding(start = 8.dp).rotate(turn))
            }
            Bar(lv.fraction, C.glow, Modifier.padding(top = 10.dp), height = 6.dp)
        }
        AnimatedVisibility(open, enter = expandVertically(iosSpring(.42)) + fadeIn(iosSpring(.42)), exit = shrinkVertically(iosSpring(.36)) + fadeOut(iosSpring(.25))) {
            Column(Modifier.padding(bottom = 8.dp)) {
                g.muscles.forEach { m ->
                    val s = vm.progress[m]
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = C.raised)
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.open(Page.MuscleInfo(m)) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(14.dp).clip(SmallShape).background(Ramp.at(s.condition)))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(m.label, style = T.strong); Text("Level ${vm.engine.level(s.exp, 1).level} · ${m.where}", style = T.small)
                            }
                            Text(s.exp.exp(), style = T.num); Text(" EXP", style = T.small)
                        }
                        ConditionLine(vm, m, Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

// ---- detail pages ----

@Composable
fun MuscleScreen(vm: AppModel, m: Muscle) {
    val best = remember(m) { vm.catalog.bestFor(m) }
    Column(Modifier.fillMaxSize()) {
        TopBar(m.label, vm::back)
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + LocalBottom.current)) {
            item {
                Panel {
                    Row { Text(m.where, style = T.small, modifier = Modifier.weight(1f)); Text("${vm.progress[m].exp.exp()} EXP", style = T.num, color = C.glow) }
                    ConditionLine(vm, m, Modifier.padding(top = 10.dp))
                }
                Heading("What trains it most", Modifier.padding(start = 4.dp, top = 24.dp))
                Text("100% means a set counts fully for this muscle.", style = T.small, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
            }
            itemsIndexed(best, key = { _, it -> it.id }) { i, e -> ExerciseRow(e, e.muscles[m] ?: 0.0, Modifier.listRow(i, best.size)) { vm.open(Page.ExerciseInfo(e.id)) } }
        }
    }
}

@Composable
private fun ExerciseRow(e: Exercise, credit: Double, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(e.name, style = T.strong); Text(e.equipmentLabel, style = T.small) }
            Text("${Math.round(credit * 100)}%", style = T.num)
        }
        Bar(credit.toFloat(), C.glow, Modifier.padding(top = 6.dp), height = 4.dp)
    }
}

@Composable
fun ExerciseScreen(vm: AppModel, id: String) {
    val e = vm.catalog[id] ?: return
    val p = vm.profile ?: return
    val siblings = remember(id) { vm.catalog.siblings(e) }
    val past = vm.workouts.asReversed().filter { w -> w.exercises.any { it.exerciseId == id } }
    Column(Modifier.fillMaxSize()) {
        TopBar(e.name, vm::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                Panel {
                    Heading("Muscles worked")
                    e.ranked.forEach { (m, c) ->
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.open(Page.MuscleInfo(m)) }.padding(vertical = 8.dp)) {
                            Row { Text(m.label, style = T.body, modifier = Modifier.weight(1f)); Text("${Math.round(c * 100)}%", style = T.num) }
                            Bar(c.toFloat(), C.glow, Modifier.padding(top = 4.dp), height = 5.dp)
                        }
                    }
                    Text(when (e.evidence) {
                        "strong" -> "Based on direct studies of this movement."
                        "moderate" -> "Based on some direct studies and similar movements."
                        else -> "Estimated from anatomy and similar movements, not directly studied."
                    }, style = T.small, modifier = Modifier.padding(top = 6.dp))
                }
                if (e.note.isNotBlank() || siblings.isNotEmpty()) {
                    Heading("${e.equipmentLabel} compared with other versions", Modifier.padding(top = 24.dp))
                    if (e.note.isNotBlank()) Text(e.note, style = T.body, modifier = Modifier.padding(top = 4.dp))
                }
            }
            items(siblings, key = { it.id }) { s ->
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.open(Page.ExerciseInfo(s.id)) }.padding(vertical = 10.dp)) {
                    Text(s.name, style = T.strong, color = C.glow)
                    if (s.note.isNotBlank()) Text(s.note, style = T.small)
                }
            }
            item { Heading("Your history", Modifier.padding(top = 24.dp, bottom = 4.dp)) }
            if (past.isEmpty()) item { Text("You haven't logged this one yet.", style = T.body, color = C.dim) }
            items(past, key = { it.id }) { w ->
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(w.date.nice(vm.today), style = T.small)
                    Text(w.exercises.filter { it.exerciseId == id }.flatMap { it.sets }.joinToString("   ") { p.show(it, e) }, style = T.num.copy(fontSize = T.body.fontSize))
                }
            }
        }
        if (vm.draft?.exercises?.none { it.exerciseId == id } != false)
            MainButton("Add to workout", Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 10.dp + LocalBottom.current)) { vm.addExercise(id); vm.goTab(Tab.TRAIN) }
        else Spacer(Modifier.height(LocalBottom.current))
    }
}

@Composable
fun SummaryScreen(vm: AppModel, id: Long) {
    val w = vm.workouts.firstOrNull { it.id == id }
    val gain = vm.progress.gains[id].orEmpty().entries.sortedByDescending { it.value.exp }
    // Start from the colours before this workout, then glide to the new ones.
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(500); shown = true }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Workout saved", style = T.big, modifier = Modifier.padding(top = 20.dp))
            Text("+${gain.sumOf { it.value.exp }.exp()} EXP", style = T.hero, color = C.glow)
            val records = vm.progress.records[id].orEmpty().mapNotNull { vm.catalog[it]?.name }
            if (records.isNotEmpty()) Text("New record: ${records.joinToString(", ")}", style = T.strong, color = C.gain)
            BodyFigures(vm.body, { m -> gain.firstOrNull { it.key == m }?.value?.let { if (shown) it.after else it.before } ?: vm.progress[m].condition }, Modifier.padding(horizontal = 30.dp), outlined = gain.map { it.key }.toSet(), labels = false)
            Text("Outlined muscles were trained in this workout. Each workout shifts their color slightly.", style = T.small)
            if (w != null) Panel {
                gain.forEachIndexed { i, (m, c) ->
                    if (i > 0) HorizontalDivider(color = C.raised)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(34.dp, 14.dp)) {
                            drawRect(Ramp.at(c.before), size = size.copy(width = size.width / 2))
                            drawRect(Ramp.at(c.after), topLeft = androidx.compose.ui.geometry.Offset(size.width / 2, 0f), size = size.copy(width = size.width / 2))
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(m.label, style = T.strong)
                            Text("Condition ${c.before.pct()} to ${c.after.pct()}", style = T.small)
                        }
                        Text("+${c.exp.exp()}", style = T.num, color = C.gain)
                    }
                }
            }
        }
        MainButton("Done", Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 10.dp + LocalBottom.current)) { vm.goTab(Tab.BODY) }
    }
}

@Composable
fun HistoryScreen(vm: AppModel) {
    val p = vm.profile ?: return
    var doomed by remember { mutableStateOf<Workout?>(null) }
    var replace by remember { mutableStateOf<Workout?>(null) }
    val list = vm.workouts.asReversed()
    Column(Modifier.fillMaxSize()) {
    TopBar("All workouts", vm::back)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp + LocalBottom.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (list.isEmpty()) item { Text("Finished workouts show up here.", style = T.body, color = C.dim) }
        items(list, key = { it.id }) { w ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Heading(w.date.nice(vm.today))
                        Text("+${vm.progress.gains[w.id].orEmpty().values.sumOf { it.exp }.exp()} EXP", style = T.small, color = C.gain)
                    }
                    IconButton({ if (vm.draft != null && vm.draft?.workoutId != w.id) replace = w else vm.edit(w) }) { Icon(Icons.Default.Edit, "Edit workout", tint = C.dim) }
                    IconButton({ doomed = w }) { Icon(Icons.Default.Delete, "Delete workout", tint = C.dim) }
                }
                w.exercises.forEach { e ->
                    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { vm.open(Page.ExerciseInfo(e.exerciseId)) }.padding(vertical = 6.dp)) {
                        Text(vm.catalog[e.exerciseId]?.name ?: e.exerciseId, style = T.strong)
                        Text(e.sets.joinToString("   ") { p.show(it, vm.catalog[e.exerciseId]) }, style = T.small)
                    }
                }
            }
        }
    }
    }
    doomed?.let { w -> Confirm("Delete this workout?", "Its EXP and color change go away too. This can't be undone.", "Delete", { doomed = null }) { vm.delete(w); doomed = null } }
    replace?.let { w -> Confirm("Discard your open workout?", "You have sets typed in Train. Editing this workout replaces them.", "Discard and edit", { replace = null }) { replace = null; vm.edit(w) } }
}
