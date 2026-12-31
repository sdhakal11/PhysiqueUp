package app.ironframe

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun NumberField(label: String, value: String, suffix: String, modifier: Modifier = Modifier, last: Boolean = false, onChange: (String) -> Unit) {
    TextField(
        value, { t -> if (t.length <= 6 && t.all { it.isDigit() || it in ".," }) onChange(t) }, modifier,
        label = { Text(label) }, suffix = { Text(suffix, style = T.small) }, textStyle = T.num, singleLine = true, shape = SmallShape, colors = fieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (last) ImeAction.Done else ImeAction.Next),
    )
}

@Composable
fun fieldColors() = androidx.compose.ui.graphics.Color.Transparent.let {
    TextFieldDefaults.colors(
        unfocusedContainerColor = C.raised, focusedContainerColor = C.raised, focusedIndicatorColor = it, unfocusedIndicatorColor = it,
        unfocusedLabelColor = C.dim, focusedLabelColor = C.glow,
    )
}

private val EXPERIENCE = listOf(0.0 to "New to it", 3.0 to "3 months", 6.0 to "6 months", 12.0 to "1 year", 24.0 to "2 years", 48.0 to "4+ years")
private val BIG_LIFTS = listOf("barbell_back_squat", "barbell_bench_press", "barbell_deadlift")

private fun String.num() = replace(',', '.').toDoubleOrNull()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileForm(vm: AppModel, button: String, onDone: () -> Unit) {
    val old = vm.profile
    var lb by rememberSaveable { mutableStateOf(old?.useLb ?: false) }
    var ft by rememberSaveable { mutableStateOf(old?.imperialHeight ?: false) }
    val inches = old?.let { Math.round(it.heightCm / 2.54 * 10) / 10.0 }
    var cm by rememberSaveable { mutableStateOf(old?.let { trimNumber(Math.round(it.heightCm * 10) / 10.0) } ?: "") }
    var feet by rememberSaveable { mutableStateOf(inches?.let { "${(it / 12).toInt()}" } ?: "") }
    var inch by rememberSaveable { mutableStateOf(inches?.let { trimNumber(it % 12) } ?: "") }
    var weight by rememberSaveable { mutableStateOf(old?.show(vm.bodyWeight?.kg ?: 0.0) ?: "") }
    var born by rememberSaveable { mutableStateOf(old?.birthYear?.toString() ?: "") }
    var sex by rememberSaveable { mutableStateOf(old?.sex) }
    val seed = old?.seed
    var months by rememberSaveable { mutableStateOf(if (old == null) null else seed?.months ?: 0.0) }
    var freq by rememberSaveable { mutableStateOf(HashMap(Group.entries.associate { g -> g.id to (seed?.sessionsPerWeek?.get(g)?.toInt() ?: if (seed == null) 1 else 0) })) }
    var lifts by rememberSaveable {
        mutableStateOf(HashMap<String, String>().apply { seed?.bestLifts?.forEach { b -> put(b.exerciseId + "/w", old.show(b.weightKg)); put(b.exerciseId + "/r", "${b.reps}") } })
    }
    fun switchUnit(toLb: Boolean) {
        if (toLb == lb) return
        val f = if (toLb) LB_PER_KG else 1 / LB_PER_KG
        fun conv(t: String) = t.num()?.let { trimNumber(Math.round(it * f * 10) / 10.0) } ?: t
        weight = conv(weight)
        lifts = HashMap(lifts.mapValues { (k, v) -> if (k.endsWith("/w")) conv(v) else v })
        lb = toLb
    }

    val height = if (ft) feet.num()?.let { it * 30.48 + (inch.num() ?: 0.0) * 2.54 } else cm.num()
    val kg = weight.num()?.let { if (lb) it / LB_PER_KG else it }
    val heightOk = height != null && height in 100.0..250.0
    val bornOk = born.isEmpty() || (born.toIntOrNull() ?: 0) in 1920..LocalDate.now().year - 13
    val weightOk = kg != null && kg in 30.0..300.0

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Heading("Height")
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("cm", !ft) { if (ft) { height?.let { cm = trimNumber(Math.round(it * 10) / 10.0) }; ft = false } }
                Choice("ft / in", ft) {
                    if (!ft) { height?.let { h -> val i = Math.round(h / 2.54 * 10) / 10.0; feet = "${(i / 12).toInt()}"; inch = trimNumber(Math.round(i % 12 * 10) / 10.0) }; ft = true }
                }
            }
            if (ft) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField("Feet", feet, "ft", Modifier.weight(1f)) { feet = it }
                NumberField("Inches", inch, "in", Modifier.weight(1f)) { inch = it }
            } else NumberField("Height", cm, "cm", Modifier.fillMaxWidth()) { cm = it }
            if (height != null && !heightOk && (cm.length >= 3 || ft)) Text("Enter a height between 100 and 250 cm.", style = T.small, color = C.fade)
        }
        Panel {
            Heading("Body weight")
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("kg", !lb) { switchUnit(false) }
                Choice("lb", lb) { switchUnit(true) }
            }
            NumberField("Body weight", weight, if (lb) "lb" else "kg", Modifier.fillMaxWidth(), last = true) { weight = it }
            if (kg != null && !weightOk && weight.length >= 2) Text("Enter a weight between ${if (lb) "67 and 660 lb" else "30 and 300 kg"}.", style = T.small, color = C.fade)
            Text("This unit is also used for your lifts.", style = T.small, modifier = Modifier.padding(top = 6.dp))
        }
        Panel {
            Heading("Sex")
            Text("Used to judge how heavy a lift is for you.", style = T.small)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Sex.entries.forEach { s -> Choice(s.label, sex == s) { sex = s } }
            }
        }
        Panel {
            Heading("Birth year")
            Text("Used to estimate the calories you burn at rest. You can leave it empty.", style = T.small, modifier = Modifier.padding(bottom = 10.dp))
            NumberField("Birth year", born, "", Modifier.fillMaxWidth(), last = true) { v -> if (v.length <= 4 && v.all { it.isDigit() }) born = v }
            if (born.length == 4 && !bornOk) Text("Enter a year between 1920 and ${LocalDate.now().year - 13}.", style = T.small, color = C.fade)
        }
        Panel {
            Heading("How long had you been lifting?")
            Text("Before your first workout in this app. It sets the color your body starts at.", style = T.small)
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EXPERIENCE.forEach { (m, l) -> Choice(l, months == m) { months = m } }
            }
            if ((months ?: 0.0) > 0) {
                Text("Usual sessions a week for each part", style = T.strong, modifier = Modifier.padding(top = 18.dp))
                Group.entries.forEach { g ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(g.label, style = T.body, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (0..3).forEach { n -> Choice("$n", freq[g.id] == n) { freq = HashMap(freq).apply { put(g.id, n) } } } }
                    }
                }
                Text("Best lifts (optional)", style = T.strong, modifier = Modifier.padding(top = 18.dp))
                Text("A recent hard set makes the starting color more accurate.", style = T.small)
                BIG_LIFTS.mapNotNull { vm.catalog[it] }.forEach { e ->
                    val w = lifts[e.id + "/w"].orEmpty(); val r = lifts[e.id + "/r"].orEmpty()
                    Text(e.name, style = T.body, modifier = Modifier.padding(top = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumberField("Weight", w, if (lb) "lb" else "kg", Modifier.weight(1f)) { v -> lifts = HashMap(lifts).apply { put(e.id + "/w", v) } }
                        NumberField("Reps", r, "", Modifier.weight(1f)) { v -> lifts = HashMap(lifts).apply { put(e.id + "/r", v) } }
                    }
                }
            }
        }
        val ready = bornOk && heightOk && weightOk && sex != null && months != null
        val missing = listOfNotNull("height".takeIf { !heightOk }, "a valid birth year".takeIf { !bornOk }, "body weight".takeIf { !weightOk }, "sex".takeIf { sex == null }, "lifting experience".takeIf { months == null })
        if (!ready) Text("Still needed: ${missing.joinToString(", ")}.", style = T.small, color = C.fade)
        MainButton(button, Modifier.fillMaxWidth(), enabled = ready) {
            // Keep the exact stored weight if the shown number wasn't edited.
            val same = old != null && weight == old.show(vm.bodyWeight?.kg ?: 0.0) && lb == old.useLb
            vm.saveProfile(
                Profile(height!!, sex!!, lb, months!!.takeIf { it > 0 }?.let { m ->
                    Seed(m, Group.entries.associateWith { (freq[it.id] ?: 0).toDouble() }, BIG_LIFTS.mapNotNull { id ->
                        val w = lifts["$id/w"]?.num(); val r = lifts["$id/r"]?.num()?.toInt()
                        if (w == null || w <= 0 || r == null || r !in 1..50) null else BestLift(id, if (lb) w / LB_PER_KG else w, r)
                    })
                }, ft, old?.startDate ?: LocalDate.now(), born.toIntOrNull()),
                if (same) vm.bodyWeight!!.kg else kg!!,
            )
            onDone()
        }
    }
}

@Composable
fun Setup(vm: AppModel, files: BackupFiles) {
    Scroll {
        Column {
            Header("Set up your body")
            Text("Your height and weight decide how fast each muscle changes color. You can edit all of this later.", style = T.body, color = C.dim, modifier = Modifier.padding(top = 6.dp))
        }
        ProfileForm(vm, "Start") {}
        QuietButton("Restore from a backup file", Modifier.fillMaxWidth(), onClick = files.restore)
    }
}

class BackupFiles(val save: () -> Unit, val restore: () -> Unit, val auto: () -> Unit)

/** Lives at the root of the app so a result still arrives if Android closed the app behind the file picker. */
@Composable
fun rememberBackupFiles(vm: AppModel): BackupFiles {
    val ctx = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    fun say(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()
    fun restore(t: String) = say(if (vm.import(t)) "Backup restored." else "That isn't a backup from this app. Nothing was changed.")
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) say(runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(vm.export().toByteArray()) }
        }.fold({ "Backup saved." }, { "The backup couldn't be saved there. Try another folder." }))
    }
    val scope = rememberCoroutineScope()
    val auto = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            say(if (vm.startBackup(uri)) "Automatic backup is on." else "Automatic backup can't use that place. Try another folder.")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            if (vm.workouts.isEmpty() && vm.draft == null) read(ctx, uri)?.let(::restore) ?: say("That file couldn't be opened.")
            else pending = "$uri"
        }
    }
    pending?.let { uri ->
        Confirm("Replace everything?", "All workouts in the app now, including one you have open, will be replaced by the backup.", "Replace", { pending = null }) {
            pending = null
            read(ctx, Uri.parse(uri))?.let(::restore) ?: say("That file couldn't be opened.")
        }
    }
    return remember(vm) { BackupFiles({ save.launch("physiqueup-backup-${vm.today}.json") }, { open.launch(arrayOf("*/*")) }, { auto.launch("physiqueup-backup.json") }) }
}

private fun read(ctx: Context, uri: Uri) = runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull()

@Composable
fun Confirm(title: String, text: String, yes: String, onClose: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, shape = CardShape, title = { Text(title, style = T.head) }, text = { Text(text, style = T.body) },
        confirmButton = { TextButton(onYes) { Text(yes, style = T.strong, color = C.danger) } },
        dismissButton = { TextButton(onClose) { Text("Cancel", style = T.strong) } },
    )
}

@Composable
fun SettingsScreen(vm: AppModel, files: BackupFiles) {
    val p = vm.profile ?: return
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", vm::back)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + LocalBottom.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ColorPanel(vm)
            BodyColorPanel(vm)
            key(p, vm.bodyWeight) { ProfileForm(vm, "Save changes", vm::back) }
            Panel {
                Heading("Body weight log")
                Text("Each workout is scored with your weight at the time.", style = T.small)
                vm.weights.asReversed().take(10).forEach { w ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(w.date.nice(vm.today), style = T.body, modifier = Modifier.weight(1f))
                        Text("${p.show(w.kg)} ${p.unit}", style = T.num)
                        if (vm.weights.size > 1) IconButton({ vm.deleteBodyWeight(w) }) { Icon(Icons.Default.Delete, "Delete this weight", tint = C.dim) }
                    }
                }
            }
            Panel {
                Heading("Backup")
                val b = vm.backup
                Text(
                    if (b.on) "Your backup file is updated after every workout, and each time you open the app once your health data has synced." else "Pick a place once, like Google Drive, and the app updates that file after every workout and each time you open it.",
                    style = T.body, color = C.dim, modifier = Modifier.padding(vertical = 8.dp),
                )
                if (b.on) {
                    b.last?.let { Text("Last backup: ${it.toLocalDate().nice(vm.today)}, ${it.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}", style = T.strong, color = C.gain) }
                    if (b.failed) Text("The latest change isn't backed up yet. The app tries again each time you open it. If this stays, choose the place again.", style = T.small, color = C.fade)
                    Spacer(Modifier.height(10.dp))
                }
                QuietButton(if (b.on) "Choose another place" else "Turn on automatic backup", Modifier.fillMaxWidth(), onClick = files.auto)
                if (b.on) TextButton(vm::stopBackup) { Text("Turn off automatic backup", style = T.strong, color = C.dim) }
                Spacer(Modifier.height(10.dp))
                QuietButton("Save one copy now", Modifier.fillMaxWidth(), onClick = files.save)
                Spacer(Modifier.height(10.dp))
                QuietButton("Restore from a backup file", Modifier.fillMaxWidth(), onClick = files.restore)
            }
        }
    }
}
