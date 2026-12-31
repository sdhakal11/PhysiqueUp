package app.ironframe

import java.time.LocalDate

/**
 * Estimated calories for one day.
 * resting: Mifflin-St Jeor. walking: ACSM walking equation, 0.5 kcal per kg per km above resting.
 * training: 3 minutes a set, rest included, at 3.5 MET (2024 Compendium 02054), above resting.
 * tracked: exercises the watch measured, minus resting. Those replace the guesses for the same activity.
 */
data class Burn(val resting: Double = 0.0, val walking: Double = 0.0, val training: Double = 0.0, val tracked: Double = 0.0) {
    val active get() = walking + training + tracked
    val total get() = resting + active
    operator fun plus(o: Burn) = Burn(resting + o.resting, walking + o.walking, training + o.training, tracked + o.tracked)
}

const val MINUTES_PER_SET = 3.0
private const val LIFTING_MET = 3.5
private const val WALK_KCAL_PER_KG_KM = 0.5
private const val STEP_PER_HEIGHT = 0.414

/** Null until the birth year is known. */
fun restingPerDay(p: Profile, kg: Double, date: LocalDate): Double? = p.birthYear?.let { y ->
    val sex = when (p.sex) { Sex.MALE -> 5.0; Sex.FEMALE -> -161.0; Sex.UNSPECIFIED -> -78.0 }
    10 * kg + 6.25 * p.heightCm - 5 * (date.year - y) + sex
}

/** [dayShare] is how much of the day has passed, so today's resting calories grow through the day. */
fun burnFor(p: Profile, kg: Double, date: LocalDate, a: DayActivity?, sets: Int, dayShare: Double = 1.0): Burn {
    val resting = restingPerDay(p, kg, date)
    // One MET is about 1 kcal per kg per hour, used when the birth year is missing.
    val restPerMinute = (resting ?: (kg * 24)) / 1440
    val steps = a?.let { (it.steps - it.sessionSteps).coerceAtLeast(0) } ?: 0
    return Burn(
        resting = (resting ?: 0.0) * dayShare,
        walking = steps * p.heightCm / 100 * STEP_PER_HEIGHT / 1000 * kg * WALK_KCAL_PER_KG_KM,
        training = if (a?.liftTracked == true) 0.0 else sets * MINUTES_PER_SET / 60 * (LIFTING_MET - 1) * kg,
        tracked = a?.let { (it.sessionKcal - restPerMinute * it.sessionMinutes).coerceAtLeast(0.0) } ?: 0.0,
    )
}

/** One calendar day with everything known about it. */
data class DayEntry(val date: LocalDate, val activity: DayActivity, val burn: Burn)

fun dayEntries(p: Profile, weights: List<BodyWeight>, activity: List<DayActivity>, workouts: List<Workout>, today: LocalDate, dayShare: Double): List<DayEntry> {
    if (weights.isEmpty()) return emptyList()
    val byDay = activity.associateBy { it.date }
    val sets = workouts.groupBy { it.date }.mapValues { (_, w) -> w.sumOf { x -> x.exercises.sumOf { it.sets.size } } }
    return (byDay.keys + sets.keys + today).filter { !it.isAfter(today) }.sorted().map { d ->
        val kg = (weights.lastOrNull { !it.date.isAfter(d) } ?: weights.first()).kg
        DayEntry(d, byDay[d] ?: DayActivity(d, 0, 0), burnFor(p, kg, d, byDay[d], sets[d] ?: 0, if (d == today) dayShare else 1.0))
    }
}
