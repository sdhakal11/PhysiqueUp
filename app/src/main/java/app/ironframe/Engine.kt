package app.ironframe

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Port of model/muscle_model.py. The rules and the research behind them are in MODEL.md. */
class ModelConfig(constants: JSONObject, standards: JSONObject) {
    private val k = constants
    fun d(name: String) = k.getDouble(name)
    private fun sexed(name: String) = k.getJSONObject(name).let { o -> bySex(o::getDouble) }

    private fun bySex(f: (String) -> Double) = mapOf(Sex.MALE to f("male"), Sex.FEMALE to f("female"), Sex.UNSPECIFIED to (f("male") + f("female")) / 2)

    val highRepStart = d("highRepStart"); val highRepSlope = d("highRepSlope"); val minPct = d("minPct"); val bestRepCap = k.getInt("bestRepCap")
    val bestWindowDays = k.getInt("bestWindowDays")
    val effortSlope = d("effortSlope"); val effortKneeQ = d("effortKneeQ"); val effortKneeValue = d("effortKneeValue"); val effortZeroQ = d("effortZeroQ")
    val sessionSetCap = d("sessionSetCap"); val overCapCredit = d("overCapCredit")
    val expPerSet = d("expPerSet"); val prBonus = d("prBonus")
    val bwExponent = d("bwExponent"); val powerFree = d("strengthPowerFree"); val powerMachine = d("strengthPowerMachine")
    val strengthMin = d("strengthMin"); val strengthMax = d("strengthMax")
    val refBodyweight = sexed("refBodyweightKg"); val refHeight = sexed("refHeightCm")
    val heightPower = d("heightPower"); val heightMin = d("heightMin"); val heightMax = d("heightMax")
    val growthK = d("growthK"); val refWeeklySets = d("refWeeklySets"); val volumeWindowDays = k.getInt("volumeWindowDays")
    val coverWindowDays = k.getInt("coverWindowDays"); val coverSets = d("coverSets")
    val fadeHalfLifeDays = d("fadeHalfLifeDays"); val fadeFloorOfPeak = d("fadeFloorOfPeak"); val regainMultiplier = d("regainMultiplier")
    val seedSetsPerWeeklySession = d("seedSetsPerWeeklySession"); val seedConsistency = d("seedConsistency"); val seedMax = d("seedMax")
    val levelBaseExp = d("levelBaseExp")
    val timed = k.getJSONArray("timedExercises").strings().toSet()
    val timedFullSeconds = d("timedFullSeconds"); val timedZeroShare = d("timedZeroShare")
    val assisted = k.getJSONArray("assistedExercises").strings().toSet()

    val levelScores = standards.getJSONArray("levelScores").doubles()
    private val std = standards.getJSONObject("standards").let { o ->
        o.keys().asSequence().associateWith { id -> listOf(Sex.MALE, Sex.FEMALE).associateWith { o.getJSONObject(id).getJSONArray(it.name.lowercase()).doubles() } }
    }
    fun standard(id: String, sex: Sex): List<Double>? = std[id]?.get(sex)

    companion object {
        fun load(ctx: Context): ModelConfig {
            fun read(n: String) = JSONObject(ctx.assets.open("data/$n.json").bufferedReader().use { it.readText() })
            return ModelConfig(read("model-constants"), read("strength-standards"))
        }
    }
}

private fun JSONArray.strings() = List(length()) { getString(it) }
private fun JSONArray.doubles() = List(length()) { getDouble(it) }

data class MuscleState(
    val exp: Double = 0.0, val condition: Double = 0.0, val peak: Double = 0.0,
    val lastTrained: LocalDate? = null, val fading: Boolean = false,
)

data class Change(val exp: Double, val before: Double, val after: Double)

data class Progress(val states: Map<Muscle, MuscleState>, val gains: Map<Long, Map<Muscle, Change>>, val records: Map<Long, Set<String>> = emptyMap()) {
    operator fun get(m: Muscle) = states[m] ?: MuscleState()
    fun exp(g: Group) = g.muscles.sumOf { this[it].exp }
    val totalExp get() = Muscle.entries.sumOf { this[it].exp }
    companion object { val EMPTY = Progress(emptyMap(), emptyMap()) }
}

/** Level, EXP into it, EXP it takes to reach the next one. */
data class LevelInfo(val level: Int, val into: Double, val need: Double) { val fraction get() = (into / need).toFloat() }

class Engine(private val k: ModelConfig, private val exercise: (String) -> Exercise?) {

    // ---- sets ----
    fun setLoad(e: Exercise, weight: Double, bw: Double): Double {
        val w = if (e.id in k.assisted) -kotlin.math.abs(weight) else weight
        val counted = e.loadType == LoadType.BODYWEIGHT_PLUS || w == 0.0
        return max(0.0, w + if (counted) e.bodyweightFraction * bw else 0.0)
    }

    /** Unloaded sets of a normally loaded lift keep their own history. */
    private fun variant(e: Exercise, weight: Double) = e.id + if (e.loadType != LoadType.BODYWEIGHT_PLUS && weight == 0.0) "#bw" else ""

    private fun pctOfMax(reps: Double): Double = when {
        reps <= 1 -> 1.0
        reps <= k.highRepStart -> 1 / (1 + reps / 30)
        else -> max(k.minPct, 1 / (1 + k.highRepStart / 30) - k.highRepSlope * (reps - k.highRepStart))
    }
    private fun e1rm(load: Double, reps: Int) = load / pctOfMax(reps.toDouble())
    fun bestE1rm(load: Double, reps: Int) = e1rm(load, min(reps, k.bestRepCap))

    private fun effort(ratio: Double): Double {
        val q = min(ratio, 1.0)
        return when {
            q >= k.effortKneeQ -> 1 - k.effortSlope * (1 - q)
            q <= k.effortZeroQ -> 0.0
            else -> k.effortKneeValue * (q - k.effortZeroQ) / (k.effortKneeQ - k.effortZeroQ)
        }
    }
    private fun timedEffort(seconds: Int, share: Double) =
        if (share < k.timedZeroShare) 0.0 else min(1.0, share) * min(1.0, seconds / k.timedFullSeconds)

    private fun standardLoad(e: Exercise, sex: Sex, bw: Double, level: Int): Double? {
        if (sex == Sex.UNSPECIFIED) return listOf(Sex.MALE, Sex.FEMALE).map { standardLoad(e, it, bw, level) ?: return null }.average()
        val s = k.standard(e.id, sex) ?: return null
        val ref = k.refBodyweight.getValue(sex)
        val extra = if (e.loadType == LoadType.BODYWEIGHT_PLUS) e.bodyweightFraction else 0.0
        return (s[level] + extra) * ref * (bw / ref).pow(k.bwExponent)
    }

    private fun strengthFactor(e: Exercise, sex: Sex, bw: Double, ref: Double): Double {
        val std = standardLoad(e, sex, bw, 2) ?: return 1.0
        if (ref <= 0) return 1.0
        val p = if (e.equipment == "machine" || e.equipment == "cable") k.powerMachine else k.powerFree
        return (ref / std).pow(p).coerceIn(k.strengthMin, k.strengthMax)
    }

    fun heightFactor(sex: Sex, cm: Double) = (k.refHeight.getValue(sex) / cm).pow(k.heightPower).coerceIn(k.heightMin, k.heightMax)

    // ---- condition ----
    private class Cond(var c: Double, var peak: Double) { fun copy() = Cond(c, peak) }

    private fun Cond.grow(sets: Double, weekSets: Double, h: Double) {
        if (sets <= 0) return
        val gain = k.growthK * h * (sets / weekSets) * sqrt(weekSets / k.refWeeklySets) * (1 - c / 100).pow(2)
        if (c < peak) {
            val fast = c + gain * k.regainMultiplier
            c = if (fast <= peak) fast else peak + (fast - peak) / k.regainMultiplier
        } else c += gain
        c = min(c, 100.0); peak = max(c, peak)
    }

    private fun Cond.fade(cover: Double) {
        val low = k.fadeFloorOfPeak * peak
        if (c <= low) return
        c = low + (c - low) * 2.0.pow(-(1 - min(1.0, cover / k.coverSets)) / k.fadeHalfLifeDays)
    }

    // ---- starting point ----
    private fun strengthScore(e: Exercise, sex: Sex, bw: Double, max1: Double): Double? {
        val pts = List(5) { standardLoad(e, sex, bw, it) ?: return null }
        val ys = k.levelScores
        if (max1 <= pts[0]) return max(0.0, ys[0] * max1 / pts[0])
        for (i in 0..3) if (max1 <= pts[i + 1]) return ys[i] + (ys[i + 1] - ys[i]) * (max1 - pts[i]) / (pts[i + 1] - pts[i])
        return ys[4]
    }

    fun seedMuscles(p: Profile, bw: Double): Map<Muscle, Double> {
        val s = p.seed ?: return Muscle.entries.associateWith { 0.0 }
        val h = heightFactor(p.sex, p.heightCm)
        val strong = HashMap<Muscle, MutableList<Double>>()
        for (b in s.bestLifts) {
            val e = exercise(b.exerciseId) ?: continue
            val sc = strengthScore(e, p.sex, bw, bestE1rm(setLoad(e, b.weightKg, bw), b.reps)) ?: continue
            for ((m, cr) in e.muscles) if (cr >= .7) strong.getOrPut(m) { mutableListOf() } += sc
        }
        return Muscle.entries.associateWith { m ->
            val freq = s.sessionsPerWeek[m.group] ?: 0.0
            var base = if (s.months <= 0 || freq <= 0) 0.0 else {
                val r = k.growthK / 100 * h * sqrt(freq * k.seedSetsPerWeeklySession / k.refWeeklySets)
                min(k.seedMax, 100 * (1 - 1 / (1 + r * (s.months * 52 / 12) * k.seedConsistency)))
            }
            strong[m]?.let { base = (base + it.average()) / 2 }
            min(k.seedMax, base)
        }
    }

    // ---- replay ----
    private class Best(val day: Long, val value: Double)
    private class DayScore(val sets: Map<Muscle, Double>, val exp: Map<Muscle, Double>, val bests: Map<String, Double>, val records: Set<String>)

    private fun scoreDay(p: Profile, bw: Double, day: Long, entries: List<LoggedExercise>, history: Map<String, List<Best>>): DayScore {
        val merged = LinkedHashMap<Pair<Exercise, String>, MutableList<SetEntry>>()
        for (x in entries) {
            val e = exercise(x.exerciseId) ?: continue
            for (s in x.sets) merged.getOrPut(e to variant(e, s.weightKg)) { mutableListOf() } += s
        }
        val raw = HashMap<Muscle, Double>(); val weighted = HashMap<Muscle, Double>(); val bonus = HashMap<Muscle, Double>()
        val bests = HashMap<String, Double>(); val records = HashSet<String>()
        for ((key, sets) in merged) {
            val (e, name) = key
            val good = sets.filter { it.reps > 0 }.map { setLoad(e, it.weightKg, bw) to it.reps }.filter { it.first > 0 }
            if (good.isEmpty()) continue
            val old = history[name].orEmpty()
            val timed = e.id in k.timed
            val best = good.maxOf { (l, r) -> if (timed) l * r else bestE1rm(l, r) }
            val ref = max(best, old.filter { day - it.day <= k.bestWindowDays }.maxOfOrNull { it.value } ?: 0.0)
            val sf = if (timed || name != e.id) 1.0 else strengthFactor(e, p.sex, bw, ref)
            val eff = good.sumOf { (l, r) -> if (timed) timedEffort(r, l * r / ref) else effort(e1rm(l, r) / ref) }
            val pr = old.isNotEmpty() && best > old.maxOf { it.value } * (1 + 5e-4) // ignores kg/lb rounding
            for ((m, cr) in e.muscles) {
                raw.merge(m, cr * eff, Double::plus); weighted.merge(m, cr * eff * sf, Double::plus)
                if (pr) bonus.merge(m, cr * sf * k.prBonus, Double::plus)
            }
            bests[name] = best
            if (pr) records += e.id
        }
        val out = HashMap<Muscle, Double>(); val exp = HashMap<Muscle, Double>()
        for ((m, r) in raw) if (r > 0) {
            val capped = if (r <= k.sessionSetCap) r else k.sessionSetCap + (r - k.sessionSetCap) * k.overCapCredit
            out[m] = capped * weighted.getValue(m) / r
            exp[m] = floor(k.expPerSet * (out.getValue(m) + (bonus[m] ?: 0.0)) + .5 + 1e-9)
        }
        return DayScore(out, exp, bests, records)
    }

    /** Works everything out from the log, so edits and deletes of old workouts just work. */
    fun replay(p: Profile, weights: List<BodyWeight>, workouts: List<Workout>, today: LocalDate): Progress {
        if (weights.isEmpty()) return Progress.EMPTY
        val byDay = workouts.filter { !it.date.isAfter(today) }.groupBy { it.date.toEpochDay() }
        val start = min(p.startDate.toEpochDay(), byDay.keys.minOrNull() ?: Long.MAX_VALUE)
        val sorted = weights.sortedBy { it.date }
        fun bw(day: Long) = (sorted.lastOrNull { it.date.toEpochDay() <= day } ?: sorted.first()).kg
        val h = heightFactor(p.sex, p.heightCm)
        val cond = seedMuscles(p, bw(start)).mapValues { Cond(it.value, it.value) }
        val exp = Muscle.entries.associateWithTo(HashMap()) { 0.0 }
        val last = HashMap<Muscle, Long>(); val fading = HashSet<Muscle>()
        val history = HashMap<String, MutableList<Best>>()
        val log = Muscle.entries.associateWith { ArrayDeque<Pair<Long, Double>>() }
        val gains = HashMap<Long, Map<Muscle, Change>>(); val records = HashMap<Long, Set<String>>()

        for (day in start..today.toEpochDay()) {
            val todays = byDay[day].orEmpty()
            var prev = DayScore(emptyMap(), emptyMap(), emptyMap(), emptySet())
            val dawn = cond.mapValues { it.value.copy() }
            // A day is scored as a whole. Two workouts on one day each get what they added.
            todays.forEachIndexed { i, w ->
                val now = scoreDay(p, bw(day), day, todays.take(i + 1).flatMap { it.exercises }, history)
                val change = HashMap<Muscle, Change>()
                for ((m, sets) in now.sets) {
                    val before = cond.getValue(m).c
                    val c = dawn.getValue(m).copy()
                    c.grow(sets, sets + log.getValue(m).sumOf { (d, s) -> if (day - d < k.volumeWindowDays) s else 0.0 }, h)
                    cond.getValue(m).apply { this.c = c.c; peak = c.peak }
                    val gained = now.exp.getValue(m) - (prev.exp[m] ?: 0.0)
                    if (sets != prev.sets[m]) change[m] = Change(max(0.0, gained), before, max(before, c.c))
                }
                gains[w.id] = change; records[w.id] = now.records - prev.records
                prev = now
            }
            prev.bests.forEach { (n, b) -> history.getOrPut(n) { mutableListOf() } += Best(day, b) }
            for (m in Muscle.entries) {
                val l = log.getValue(m)
                prev.sets[m]?.takeIf { it > 0 }?.let { l.addLast(day to it); last[m] = day; exp.merge(m, prev.exp.getValue(m), Double::plus) }
                while (l.isNotEmpty() && day - l.first().first >= k.coverWindowDays) l.removeFirst()
                var cover = l.sumOf { it.second }
                // The starting level holds through any back-dated workouts and for two weeks after setup.
                if (p.seed != null && day < p.startDate.toEpochDay() + k.coverWindowDays) cover += k.coverSets
                val c = cond.getValue(m); val was = c.c
                c.fade(cover)
                // Only call it fading once it has visibly dropped, not for a lightly used helper muscle.
                if (c.c < was && c.peak - c.c > 1) fading += m else fading -= m
            }
        }
        return Progress(Muscle.entries.associateWith { m ->
            MuscleState(exp.getValue(m), cond.getValue(m).c, cond.getValue(m).peak, last[m]?.let(LocalDate::ofEpochDay), m in fading)
        }, gains, records)
    }

    /** Far above this person's own best or an elite lifter: probably a typing slip, which would skew scoring for months. */
    fun suspicious(e: Exercise, s: SetEntry, p: Profile, bw: Double, earlier: List<List<SetEntry>>): Boolean {
        if (e.id in k.timed) return false
        fun best(x: SetEntry) = bestE1rm(setLoad(e, x.weightKg, bw), x.reps)
        val now = best(s)
        val own = if (earlier.size >= 2) earlier.flatten().maxOfOrNull(::best) else null
        val elite = standardLoad(e, p.sex, bw, 4)
        return own != null && own > 0 && now > 1.5 * own || elite != null && now > 1.5 * elite
    }

    /** Level L starts at 50 * n * L * (L - 1), where n is how many muscles are added up. */
    fun level(exp: Double, muscles: Int): LevelInfo {
        val b = k.levelBaseExp * muscles
        var l = 1
        while (exp >= b * l * (l + 1)) l++
        return LevelInfo(l, exp - b * l * (l - 1), b * 2 * l)
    }
}
