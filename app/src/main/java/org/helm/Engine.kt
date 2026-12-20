package org.helm

import androidx.room.*
import java.time.*
import java.util.UUID
import kotlin.math.roundToInt

const val MINUTE = 60_000L
enum class SleepRole(val label: String) {
    BEDTIME("Bedtime"), WAKE("Wake up");
    companion object {
        fun legacy(label:String?) = entries.find { it.label==label }
    }
}
enum class Result { DONE, SKIPPED, UNANSWERED, UNDELIVERED }

@Entity
data class Routine(
    val title: String,
    val category: String,
    val minute: Int,
    val anchor: Long,
    val every: Int = 1,
    val weekdays: Int = 0,
    val attempts: Int = 3,
    val interval: Int = 5,
    val monthDay: Int = 0,
    val payment: Boolean = false,
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val deleted: Boolean = false,
    val family: String? = null,
    val retiredAt: Long? = null,
    val changedAt: Long? = null,
    val activeFrom: Long? = null,
    val amount: Long? = null,
    val prepMinutes: Int? = null,
    val incomplete: String? = null,
    val guide: String? = null,
    val installments: Int? = null,
    val principal: Long? = null,
    val scheduledFor: Long? = null,
    val sleepRole: SleepRole? = null,
    val activityType: String? = null
) {
    init {
        require(minute in 0..1439 && every > 0 && interval > 0 && attempts > 0)
        require(weekdays in 0..127 && monthDay in 0..31)
    }
    fun includes(date: LocalDate): Boolean {
        val delta = date.toEpochDay() - anchor
        return delta >= 0 && when {
            monthDay > 0 -> date.dayOfMonth == minOf(monthDay, date.lengthOfMonth())
            weekdays != 0 -> weekdays and (1 shl (date.dayOfWeek.value - 1)) != 0
            else -> delta % every == 0L
        }
    }
    fun next(start: LocalDate): LocalDate {
        val day = maxOf(start.toEpochDay(), anchor)
        if (monthDay == 0 && weekdays == 0)
            return LocalDate.ofEpochDay(day + (every - (day - anchor) % every) % every)
        return generateSequence(LocalDate.ofEpochDay(day)) { it.plusDays(1) }.first(::includes)
    }
    fun due(day: Long, zone: ZoneId) = LocalDate.ofEpochDay(day)
        .atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()
}

@Entity(primaryKeys = ["task", "day"], indices = [Index("result")])
data class Occurrence(
    val task: String,
    val day: Long,
    val sent: Int = 0,
    val last: Long = 0,
    val result: Result? = null,
    val resolved: Long? = null,
    val originalMinute: Int? = null,
    val label: String? = null,
    val movedDay: Long? = null,
    val movedMinute: Int? = null,
    val flexible: Boolean? = null,
    val revision: String? = null,
    val paidAmount: Long? = null,
    val prepSent: Boolean? = null,
    val balance: Long? = null,
    val borrowed: Long? = null,
    val sleepRole: SleepRole? = null,
    val income: Long? = null,
    val extraIncome: Long? = null,
    val cycleStart: Long? = null
) {
    val key get() = "$task/$day" + (revision?.let { "/$it" } ?: "")
    val date get() = movedDay ?: day
    fun minuteOf(r: Routine) = movedMinute ?: originalMinute ?: r.minute
    fun dueAt(r: Routine, zone: ZoneId) = LocalDate.ofEpochDay(date)
        .atTime(minuteOf(r)/60, minuteOf(r)%60).atZone(zone).toInstant().toEpochMilli()
    fun moved(to: LocalDateTime) = copy(movedDay = to.toLocalDate().toEpochDay(),
        movedMinute = to.hour * 60 + to.minute, sent = 0, last = 0, flexible = null,
        revision = UUID.randomUUID().toString(), prepSent = false)
    fun finish(action: Result, now: Long) =
        if (result == null) copy(result = action, resolved = now) else this
}

sealed interface Step {
    data class Wait(val until: Long) : Step
    data class Close(val reason: Result) : Step
    data object Post : Step
    data object Idle : Step
}

fun plan(r: Routine, o: Occurrence, now: Long, zone: ZoneId): Step {
    if (r.deleted || r.incomplete != null || o.result != null) return Step.Idle
    if (o.sent == 0) {
        val due = o.dueAt(r, zone)
        val cutoff = if (r.financial) LocalDate.ofEpochDay(o.date + 1)
            .atStartOfDay(zone).toInstant().toEpochMilli() else due + 30 * MINUTE
        return when {
            now < due -> Step.Wait(due)
            now >= cutoff -> Step.Close(Result.UNDELIVERED)
            else -> Step.Post
        }
    }
    val final = o.sent >= r.attempts || (o.flexible == true && !r.financial)
    val next = o.last + (if (final) 30 else r.interval) * MINUTE
    return when {
        now < next -> Step.Wait(next)
        final || now >= next + 30 * MINUTE -> Step.Close(Result.UNANSWERED)
        else -> Step.Post
    }
}

fun consistency(results: List<Result?>): Int? {
    val eligible = results.filterNotNull().filter { it != Result.UNDELIVERED }
    if (eligible.isEmpty()) return null
    return (100.0 * eligible.count { it == Result.DONE } / eligible.size).roundToInt()
}

val Routine.financial get() = category == "Finance" || payment
val Routine.checkIn get() = financial && !payment
// A history-only bill retains its identity for Insights, with no restorable schedule.
internal const val HISTORY_ONLY = "History only"
internal val Routine.historyOnly get() = incomplete == HISTORY_ONLY

val Routine.group get() = family ?: id

fun Routine.firstDate(today: LocalDate): LocalDate =
    next(maxOf(today, LocalDate.ofEpochDay(activeFrom ?: anchor)))

internal val Routine.effectiveRole get() =
    if(category=="Sleep") sleepRole ?: SleepRole.legacy(title) else null

fun Routine.newOccurrence(day: Long) = Occurrence(
    id, day, cycleStart = if(checkIn && monthDay>0) cycleStartFor(day,monthDay) else null, originalMinute = minute, label = title, sleepRole = effectiveRole, revision = UUID.randomUUID().toString()
)

fun Routine.activate(now: LocalDateTime, previous: Routine? = null): Routine {
    val from = now.toLocalDate().plusDays(if (minute <= now.hour * 60 + now.minute) 1 else 0)
    val sameCycle = previous != null && previous.every == every &&
        previous.weekdays == weekdays && previous.monthDay == monthDay
    return copy(anchor = if (sameCycle) previous.anchor else from.toEpochDay(),
        activeFrom = from.toEpochDay(), deleted = false, retiredAt = null)
}

fun paidMinorUnits(text: String): Long? = text.trim().replace(',', '.')
    .takeIf { it.matches(Regex("""[0-9]{1,10}(\.[0-9]{1,2})?""")) }
    ?.toBigDecimal()?.movePointRight(2)?.longValueExact()?.takeIf { it > 0 }

fun Long.asMad() = java.math.BigDecimal.valueOf(this, 2).stripTrailingZeros().toPlainString() + " MAD"
