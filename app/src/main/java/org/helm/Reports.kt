package org.helm

import java.time.LocalDate

// A monthly check-in closes the cycle on its scheduled day, even when answered later.
internal fun cycleStartFor(end:Long,dayOfMonth:Int):Long {
    val date=LocalDate.ofEpochDay(end)
    val prior=date.minusMonths(1)
    return prior.withDayOfMonth(dayOfMonth.takeIf { it in 1..31 }?.coerceAtMost(prior.lengthOfMonth())
        ?: prior.dayOfMonth).toEpochDay()+1
}

internal fun validIncome(income:Long?,extra:Long?) =
    (income==null || income in 0..999999999999L) && (extra==null || extra in 0..999999999999L && income!=null)

internal val Occurrence.received:Long? get()=income?.plus(extraIncome?:0L)

internal val titleOptions=mapOf(
    "Sleep" to listOf("Bedtime","Wake up"),
    "Nutrition" to listOf("Breakfast","Lunch","Dinner","Snack","Pre-workout meal","Post-workout meal"),
    "Fitness" to listOf("Gym","Walking","Running","Cycling","Swimming","Strength training","Stretching","Home workout"),
    "Finance" to listOf("Rent","Electricity","Water","Internet","Phone bill","Loan payment","Insurance","Subscription","Gym membership"),
    "Other" to listOf("Drink water","Take medication","Read","Clean the house","Do laundry","Buy groceries",
        "Water plants","Call family","Personal care","Meditate","Pray","Journal","Plan tomorrow")
)
internal fun titleKind(category:String,title:String)=titleOptions[category]?.find { it.equals(title.trim(),true) }
    ?.takeIf { category=="Nutrition" || category=="Fitness" }

internal fun titleChoices(category:String,query:String,tasks:List<Routine>):List<String> {
    val same=tasks.filter { it.category==category && it.scheduledFor==null && !it.deleted }
    val active=same.map { it.title.lowercase() }.toSet()
    val custom=same.filter { it.incomplete==null }.sortedByDescending { it.changedAt?:0 }
        .distinctBy { it.group }.map { it.title }.groupingBy { it }.eachCount()
    val options=titleOptions[category].orEmpty()
    return (options+custom.keys).distinctBy { it.lowercase() }.filter { it.contains(query.trim(),true) }
        .sortedWith(compareBy<String> { it.lowercase() in active }.thenByDescending { custom[it]?:0 })
}

// null means there is no usable evidence for the selected period.
internal data class OutcomeCount(val done:Int,val total:Int) {
    val percent:Int? get()=if(total>0) ((100L*done+total/2)/total).toInt() else null
    val fraction get()="$done of $total"
}

internal fun List<Occurrence>.countDone()=OutcomeCount(count { it.result==Result.DONE },size)

internal class ReportData(val byId:Map<String,Routine>,val rows:List<Occurrence>,val locked:Boolean) {
    fun forCurrency(code:String):ReportData {
        val accounts=byId.filterValues { it.financial && it.currency==code }
        return ReportData(accounts,rows.filter { it.task in accounts },locked)
    }

    fun inRange(start:Long,end:Long,category:String="",group:String="")=rows.filter { o ->
        val r=byId[o.task] ?: return@filter false
        o.date in start..end && o.result!=null && !(r.financial && locked) &&
            (category.isEmpty() || r.category==category) && (group.isEmpty() || r.group==group)
    }
    fun eligible(events:List<Occurrence>)=events.filter {
        it.flexible!=true && it.result!=Result.UNDELIVERED && it.result!=null && byId[it.task]?.checkIn==false
    }
    fun routineRows(events:List<Occurrence>)=events.groupBy { byId.getValue(it.task).group }
    fun observation(events:List<Occurrence>):Pair<String,String>? {
        // Only describe observed outcomes. No causal guesses or comparisons of tiny samples.
        val groups=routineRows(events).values.sortedByDescending { group -> group.count { it.result!=Result.DONE } }
        for(group in groups) {
            if(group.size<7 || group.count { it.result!=Result.DONE }<3) continue
            val r=byId.getValue(group.first().task)
            val (weekdays,weekends)=group.partition { LocalDate.ofEpochDay(it.date).dayOfWeek.value<=5 }
            val a=weekdays.countDone()
            val b=weekends.countDone()
            if(a.total>=5 && b.total>=4 && kotlin.math.abs(a.percent!!-b.percent!!)>=20)
                return r.group to "Weekdays · ${a.fraction} done\nWeekends · ${b.fraction} done"
            val skipped=group.count { it.result==Result.SKIPPED }
            val ignored=group.count { it.result==Result.UNANSWERED }
            return r.group to "$skipped skipped · $ignored unanswered"
        }
        return null
    }
}

internal data class Cycle(val start:Long,val end:Long)
internal fun cycleEndingBy(today:Long,monthDay:Int,offset:Int):Cycle {
    val date=LocalDate.ofEpochDay(today)
    val month=java.time.YearMonth.from(date)
    val day=monthDay.coerceIn(1,31)
    val shift=if(date.dayOfMonth<minOf(day,month.lengthOfMonth())) 1 else 0
    val until=month.minusMonths(offset.toLong()+shift)
    val end=until.atDay(minOf(day,until.lengthOfMonth())).toEpochDay()
    return Cycle(cycleStartFor(end,day),end)
}

internal fun shareOfIncome(payments:Long,received:Long?):String? {
    if(received==null || received<=0) return null
    return payments.toBigDecimal().movePointRight(2)
        .divide(received.toBigDecimal(),0,java.math.RoundingMode.HALF_UP).toPlainString()+"%"
}
