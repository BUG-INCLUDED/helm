package org.helm

import android.content.Context
import android.content.SharedPreferences
import java.time.*

fun Context.options(): SharedPreferences = getSharedPreferences("options", Context.MODE_PRIVATE)

fun SharedPreferences.isFlexible(today: LocalDate = LocalDate.now()) =
    getLong("flexUntil", Long.MIN_VALUE) >= today.toEpochDay()

// All mutations below run inside the same serialized Room transaction as the action.
fun Records.resolve(expected: Occurrence, outcome: Result, flexible: Boolean,
                    confirmedAmount: Long? = null, at: Long = System.currentTimeMillis(),
                    balance: Long? = null, borrowed: Long? = null, updateAmount: Boolean = false,
                    income: Long? = expected.income, extraIncome: Long? = expected.extraIncome) {
    val o = find(expected.task,expected.day) ?: return
    if (o.key != expected.key || o.result != expected.result) return
    val r = task(o.task) ?: return
    if (r.incomplete != null || r.deleted && o.result == null) return
    val snapshot = r.checkIn && outcome == Result.DONE
    if (snapshot && (balance == null || borrowed == null || borrowed < 0)) return
    if (snapshot) {
        check(o == expected)
        require(validIncome(income,extraIncome))
    }
    if (r.payment && outcome == Result.DONE && (confirmedAmount ?: 0L) <= 0) return
    if (r.payment && outcome == Result.DONE) {
        if (r.installments != null && o.result != Result.DONE && confirmed(r.id) >= r.installments)
            error("All instalments already confirmed")
        if (updateAmount) save(r.copy(amount=confirmedAmount))
    }
    store(o.copy(income=if(snapshot) income else null, extraIncome=if(snapshot) extraIncome else null,
        cycleStart=if(snapshot) o.cycleStart ?: cycleStartFor(o.day,r.monthDay) else o.cycleStart,
        balance=if(snapshot) balance else null, borrowed=if(snapshot) borrowed else null,
        result = outcome, resolved = at, label = o.label ?: r.title,
        flexible = o.flexible ?: flexible, originalMinute = o.originalMinute ?: r.minute,
        paidAmount = if (r.payment && outcome == Result.DONE) confirmedAmount else null))
}

// Only undo the exact, unmodified Today action. A later correction or edit wins.
internal fun Records.undoToday(before:Occurrence, after:Occurrence, routine:Routine):Boolean {
    if (routine.financial || routine.deleted || (before.result!=null && before.result!=Result.UNANSWERED) || after.result==null ||
        before.key!=after.key || before.task!=routine.id || task(routine.id)!=routine ||
        find(after.task,after.day)!=after) return false
    store(before.copy(revision=java.util.UUID.randomUUID().toString()))
    return true
}

fun Records.reschedule(expected: Occurrence, target: LocalDateTime) {
    val o = find(expected.task,expected.day) ?: return
    if (o.key != expected.key || o.result != null || target <= LocalDateTime.now()) return
    if (task(o.task)?.deleted != false) return
    store(o.moved(target))
}

internal fun Records.moveFutureOccurrence(
    slot:Routine, original:LocalDate, target:LocalDateTime, now:LocalDateTime=LocalDateTime.now()
) {
    val current=task(slot.id)
    val day=original.toEpochDay()
    check(current==slot && !current.deleted && current.incomplete==null && current.scheduledFor==null)
    check(original>now.toLocalDate() && target>now && current.firstDate(original)==original)
    check(scheduled().none { it.group==current.group && day>=checkNotNull(it.scheduledFor) })
    check(current.installments==null || confirmed(current.id)<current.installments)
    val occurrence=find(current.id,day)?:current.newOccurrence(day)
    check(occurrence.result==null)
    store(occurrence.moved(target))
}

fun Records.retire(r: Routine, now: Long = System.currentTimeMillis()) {
    clearPending(r.id)
    save(r.copy(deleted = true, retiredAt = now))
}

fun Records.restore(r: Routine, now: LocalDateTime = LocalDateTime.now()) {
    val current=task(r.id) ?: return
    if(current!=r || !current.deleted || current.historyOnly) return
    clearPending(current.id)
    save(current.activate(now,current))
}

internal fun Records.deletePermanently(expected:Routine) {
    val current=task(expected.id)
    check(current==expected && current.deleted && !current.historyOnly && current.scheduledFor==null)
    if(current.payment) {
        snapshot(current.id,current.minute,current.title)
        clearPending(current.id)
        save(Routine(
            title=current.title,category=current.category,minute=current.minute,anchor=0L,
            payment=true,currency=current.currency,id=current.id,deleted=true,family=current.family,incomplete=HISTORY_ONLY
        ))
    } else {
        deleteTaskHistory(current.id)
        deleteTask(current.id)
    }
}

internal fun Records.erasePayment(expected:Occurrence) {
    val current=find(expected.task,expected.day)
    check(current==expected && current.paidAmount!=null && current.result==Result.DONE &&
        task(current.task)?.payment==true)
    // Keep the occurrence and its completion for Insights and instalment reminders.
    store(current.copy(paidAmount=null))
}

// Keep a stable slot id where possible. Completed rows retain the old label and time.
fun Records.replaceSlots(old: List<Routine>, draft: Routine, minutes: List<Int>,
                         now: LocalDateTime = LocalDateTime.now(), boundary: LocalDate? = null) {
    val stamp = boundary?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        ?: System.currentTimeMillis()
    val family = old.firstOrNull()?.group ?: draft.id
    val unused = old.toMutableList()
    val matches = minutes.distinct().associateWith { minute ->
        unused.find { it.minute == minute }?.also { unused.remove(it) }
    }
    for ((minute, match) in matches) {
        val prior = match ?: unused.removeFirstOrNull()
        val id = prior?.id ?: if (old.isEmpty() && minute == draft.minute) draft.id
            else java.util.UUID.randomUUID().toString()
        val updated = draft.copy(id = id, family = family, minute = minute, changedAt = stamp)
        if (prior == null) {
            save(boundary?.let { updated.copy(anchor=it.toEpochDay(),activeFrom=it.toEpochDay()) } ?: updated.activate(now))
            continue
        }
        require(!prior.financial || prior.currency == draft.currency)
        snapshot(id,prior.minute,prior.title)
        val timingChanged = prior.incomplete != null || prior.minute != minute || prior.every != draft.every ||
            prior.weekdays != draft.weekdays || prior.monthDay != draft.monthDay
        val next = if(boundary!=null) {
            val sameCycle=prior.every==updated.every && prior.weekdays==updated.weekdays &&
                prior.monthDay==updated.monthDay && prior.incomplete==null
            updated.copy(anchor=if(sameCycle) prior.anchor else boundary.toEpochDay(),activeFrom=boundary.toEpochDay())
        } else if (timingChanged) updated.activate(now,prior)
            else updated.copy(activeFrom=prior.activeFrom, anchor=prior.anchor)
        val existing = upcoming(id)
        clearPending(id)
        save(next)
        for (o in existing) {
            if(boundary!=null) {
                when {
                    o.movedDay!=null -> store(o)
                    o.day<boundary.toEpochDay() && o.sent>0 ->
                        store(o.finish(Result.UNANSWERED,stamp))
                }
            } else if (o.movedDay != null || !timingChanged || o.sent > 0 && prior.minute == minute)
                store(o.copy(label = next.title, sleepRole = next.effectiveRole))
        }
    }
    unused.forEach { r ->
        if(boundary!=null) upcoming(r.id).filter { it.day<boundary.toEpochDay() && it.sent>0 }.forEach {
            store(it.finish(Result.UNANSWERED,stamp))
        }
        retire(r,stamp)
    }
}

// Persist the entire draft together. Its slots have no occurrences until activation.
internal fun Records.scheduleChange(group:String,draft:Routine,minutes:List<Int>,date:LocalDate,
                                    today:LocalDate=LocalDate.now()) {
    require(date>today && minutes.isNotEmpty())
    require(allTasks().any { it.group==group && !it.deleted && it.scheduledFor==null &&
        (!it.financial || it.currency==draft.currency) })
    cancelChange(group)
    for(minute in minutes.distinct()) save(draft.copy(
        id=java.util.UUID.randomUUID().toString(),family=group,minute=minute,scheduledFor=date.toEpochDay()
    ))
}

internal fun Records.applyScheduleChanges(today:LocalDate) {
    scheduled().groupBy { it.group }.forEach { (group,slots) ->
        val date=LocalDate.ofEpochDay(checkNotNull(slots.first().scheduledFor))
        if(date>today) return@forEach
        val old=allTasks().filter { !it.deleted && it.scheduledFor==null && it.group==group }
        if(old.isNotEmpty()) replaceSlots(old,slots.first().copy(scheduledFor=null),
            slots.map { it.minute },boundary=date)
        cancelChange(group)
    }
}
