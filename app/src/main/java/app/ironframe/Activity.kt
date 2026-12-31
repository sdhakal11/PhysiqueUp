package app.ironframe

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId

/** [sessionKcal], [sessionMinutes] and [sessionSteps] cover only exercises the tracker measured calories for. */
data class DayActivity(
    val date: LocalDate, val steps: Long, val exerciseMinutes: Long,
    val sessionKcal: Double = 0.0, val sessionMinutes: Long = 0, val sessionSteps: Long = 0, val liftTracked: Boolean = false,
    val sleepMinutes: Long = 0, val heartLow: Long = 0, val heartAvg: Long = 0,
)

enum class HealthStatus { MISSING, OFF, ON }

/** Steps and exercise time. Kept separate from the muscle scores. */
interface ActivitySource {
    suspend fun status(): HealthStatus
    /** Every day from [from] to [today] that has something recorded. */
    suspend fun days(from: LocalDate, today: LocalDate): List<DayActivity>
    /** How far back this app may read. */
    suspend fun earliest(today: LocalDate): LocalDate
    suspend fun pulse(): Pulse? = null
}

/** One heart rate reading. */
data class Pulse(val bpm: Long, val at: Instant)

val HEALTH_PERMISSIONS = setOf(
    HealthPermission.getReadPermission(StepsRecord::class), HealthPermission.getReadPermission(ExerciseSessionRecord::class),
    HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class), HealthPermission.getReadPermission(HeartRateRecord::class),
    HealthPermission.getReadPermission(SleepSessionRecord::class),
)
private val LIFTING = setOf(
    ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING, ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS,
)

/** Samsung Health and other trackers write to Health Connect; this reads the combined totals, which avoid double counting. */
class HealthConnectSource(private val ctx: Context) : ActivitySource {
    private val client by lazy { HealthConnectClient.getOrCreate(ctx) }

    override suspend fun status(): HealthStatus = when {
        HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE -> HealthStatus.MISSING
        client.permissionController.getGrantedPermissions().any { it in HEALTH_PERMISSIONS } -> HealthStatus.ON
        else -> HealthStatus.OFF
    }

    override suspend fun earliest(today: LocalDate): LocalDate =
        if (HISTORY in client.permissionController.getGrantedPermissions()) today.minusYears(3) else today.minusDays(29)

    override suspend fun days(from: LocalDate, today: LocalDate): List<DayActivity> = withContext(Dispatchers.Default) {
        val granted = client.permissionController.getGrantedPermissions()
        // Either one can be refused on its own; asking for a refused one would fail the whole read.
        val metrics = buildSet {
            if (HealthPermission.getReadPermission(StepsRecord::class) in granted) add(StepsRecord.COUNT_TOTAL)
            if (HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted) add(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)
            if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) { add(HeartRateRecord.BPM_MIN); add(HeartRateRecord.BPM_AVG) }
        }
        val out = mutableListOf<DayActivity>()
        var start = from
        while (!start.isAfter(today)) {
            val end = minOf(start.plusDays(90), today.plusDays(1))
            val range = TimeRangeFilter.between(start.atStartOfDay(), end.atStartOfDay())
            val sleep = if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) sleepByDay(range) else emptyMap()
            val sessions = if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted && HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted) sessionsByDay(range, StepsRecord.COUNT_TOTAL in metrics) else emptyMap()
            val totals = if (metrics.isEmpty()) emptyMap() else client.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(metrics, range, Period.ofDays(1))
            ).associate { it.startTime.toLocalDate() to it.result }
            for (d in totals.keys + sleep.keys + sessions.keys) {
                val r = totals[d]
                out += (sessions[d] ?: DayActivity(d, 0, 0)).copy(
                    steps = r?.get(StepsRecord.COUNT_TOTAL) ?: 0, exerciseMinutes = r?.get(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)?.toMinutes() ?: 0,
                    sleepMinutes = sleep[d] ?: 0, heartLow = r?.get(HeartRateRecord.BPM_MIN) ?: 0, heartAvg = r?.get(HeartRateRecord.BPM_AVG) ?: 0,
                )
            }
            start = end
        }
        out.filter { it.steps > 0 || it.exerciseMinutes > 0 || it.sleepMinutes > 0 || it.heartAvg > 0 }
    }

    override suspend fun pulse(): Pulse? {
        if (HealthPermission.getReadPermission(HeartRateRecord::class) !in client.permissionController.getGrantedPermissions()) return null
        val now = Instant.now()
        val r = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(7)), now), ascendingOrder = false, pageSize = 5))
        return r.records.flatMap { it.samples }.maxByOrNull { it.time }?.let { Pulse(it.beatsPerMinute, it.time) }
    }

    private suspend inline fun <reified R : Record> all(range: TimeRangeFilter): List<R> = buildList {
        var page: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(R::class, range, pageToken = page))
            addAll(r.records); page = r.pageToken
        } while (page != null)
    }

    private fun Instant.day() = atZone(ZoneId.systemDefault()).toLocalDate()

    /** A night belongs to the day it ended on. If two apps recorded it, the longer one counts. */
    private suspend fun sleepByDay(range: TimeRangeFilter): Map<LocalDate, Long> = all<SleepSessionRecord>(range).groupBy { it.endTime.day() }
        .mapValues { (_, l) -> l.groupBy { it.metadata.dataOrigin }.values.maxOf { g -> g.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() } } }

    /** Calories the tracker measured during exercises. Whole-day totals from other apps are ignored. */
    private suspend fun sessionsByDay(range: TimeRangeFilter, countSteps: Boolean): Map<LocalDate, DayActivity> {
        val kcal = all<TotalCaloriesBurnedRecord>(range).groupBy { it.metadata.dataOrigin }.mapValues { (_, l) -> l.sortedBy { it.startTime } }
        class Hit(val s: ExerciseSessionRecord, val minutes: Long, val kcal: Double)
        val hits = all<ExerciseSessionRecord>(range).mapNotNull { s ->
            val own = kcal[s.metadata.dataOrigin].orEmpty(); val from = s.startTime.minusSeconds(60)
            val at = own.binarySearch { if (it.startTime < from) -1 else 1 }.inv()
            val sum = own.subList(at, own.size).asSequence().takeWhile { it.startTime <= s.endTime }.filter { !it.endTime.isAfter(s.endTime.plusSeconds(60)) }.sumOf { it.energy.inKilocalories }
            if (sum > 0) Hit(s, Duration.between(s.startTime, s.endTime).toMinutes(), sum) else null
        }
        return hits.groupBy { it.s.startTime.day() }.mapValues { (d, l) ->
            val best = l.groupBy { it.s.metadata.dataOrigin }.values.maxBy { g -> g.sumOf { it.kcal } }
            // Steps taken during these are already in their calories.
            val steps = if (!countSteps) 0L else best.sumOf { h ->
                client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(h.s.startTime, h.s.endTime)))[StepsRecord.COUNT_TOTAL] ?: 0L
            }
            DayActivity(d, 0, 0, best.sumOf { it.kcal }, best.sumOf { it.minutes }, steps, best.any { it.s.exerciseType in LIFTING })
        }
    }

    /** What to ask for. Reading older days needs its own permission, which older phones don't have. */
    fun permissions(): Set<String> = HEALTH_PERMISSIONS + if (
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    ) setOf(HISTORY) else emptySet()

    private companion object { const val HISTORY = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY }
}

fun minutes(m: Long) = if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"

@Composable
fun ActivityPanel(vm: AppModel) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { } // Coming back to the app reads the new data.
    when {
        vm.health == null -> Unit
        vm.health == HealthStatus.MISSING -> Panel {
            Heading("Connect your watch")
            Text("This needs Health Connect, a free Google app that Samsung Health shares with.", style = T.body, color = C.dim, modifier = Modifier.padding(vertical = 8.dp))
            QuietButton("Get Health Connect", Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"))) }
            }
        }
        vm.health == HealthStatus.OFF -> Panel {
            Heading("Connect your watch")
            Text("Get steps, calories, sleep and heart rate from your Galaxy Watch. First, in Samsung Health, open Settings, then Health Connect, and allow everything. Then connect here.", style = T.body, color = C.dim, modifier = Modifier.padding(vertical = 8.dp))
            QuietButton("Connect", Modifier.fillMaxWidth()) { ask.launch(HealthConnectSource(ctx.applicationContext).permissions()) }
        }
        else -> ActivityTiles(vm)
    }
}

/** Android opens this from the Health Connect permission screen to explain why the app asks. */
class HealthInfoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            IronTheme {
                Column(Modifier.fillMaxSize().wallpaper().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Title("How PhysiqueUp uses your health data")
                    Text("It reads your steps, exercises, calories, sleep and heart rate to show your activity and estimate calories. Daily totals are saved on this phone and in the backups you turn on. They are never sent anywhere else.", style = T.body)
                }
            }
        }
    }
}
