package org.helm

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.DateTimeFormatter

@Composable private fun Metric(name:String,value:String,context:String) {
    Column(Modifier.fillMaxWidth().padding(top=20.dp,bottom=6.dp)) {
        Text(name,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
        Text(value,Modifier.padding(vertical=4.dp).semantics { heading() },
            fontSize=32.sp,lineHeight=37.sp,letterSpacing=(-1).sp,fontWeight=FontWeight.Bold)
        if(context.isNotEmpty()) Caption(context)
    }
}

@Composable private fun Breakdown(name:String,body:@Composable ColumnScope.()->Unit) {
    GroupTitle(name)
    Column(Modifier.fillMaxWidth().background(subtle,panel).padding(horizontal=14.dp,vertical=2.dp),
        content=body)
}

@Composable private fun Figure(label:String,value:String,count:String="",action:(()->Unit)?=null) {
    val click=if(action!=null) Modifier.clickable(role=Role.Button,onClick=action) else Modifier
    val large=LocalDensity.current.fontScale>1.35f
    @Composable fun Value() {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if(count.isNotEmpty()) Caption(count)
            Text(value,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
            if(action!=null) Text("›",Modifier.clearAndSetSemantics {},fontSize=18.sp)
        }
    }
    val mod=Modifier.fillMaxWidth().then(click).heightIn(min=52.dp).padding(vertical=8.dp)
    if(large) Column(mod) { Text(label);Value() }
    else Row(mod,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Medium)
        Value()
    }
}

@Composable private fun ReportLink(text:String,action:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=50.dp).clickable(role=Role.Button,onClick=action),
        verticalAlignment=Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=15.sp)
        Caption("›")
    }
}

@Composable private fun ReportMenu(value:String,modifier:Modifier,body:@Composable ColumnScope.(()->Unit)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).border(1.dp,MaterialTheme.colorScheme.outlineVariant,shape)
            .clickable(role=Role.Button) { expanded=true }.padding(horizontal=10.dp,vertical=6.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(value,Modifier.weight(1f),fontSize=14.sp,fontWeight=FontWeight.Medium)
            Chevron(expanded)
        }
        DropdownMenu(expanded,{expanded=false},modifier=Modifier.heightIn(max=440.dp)) { body { expanded=false } }
    }
}

@Composable internal fun Insights(tasks:List<Routine>,today:Long,scroll:ScrollState) {
    val db=Delivery.database(LocalContext.current).records()
    val locale=LocalLocale.current.platformLocale
    val locked=LocalFinancialAccess.current.locked
    var category by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableIntStateOf(28) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var cycle by rememberSaveable { mutableStateOf(true) }
    var history by rememberSaveable { mutableStateOf(false) }
    var gaps by rememberSaveable { mutableStateOf(false) }
    var weeks by rememberSaveable { mutableStateOf(false) }
    var allNights by rememberSaveable { mutableStateOf(false) }
    var correction by rememberSaveable { mutableStateOf("") }
    val byId=remember(tasks) { tasks.associateBy { it.id } }
    val routines=remember(tasks,locked) { tasks.filter { (!locked || !it.financial) && (it.incomplete==null || it.historyOnly) }
        .sortedBy { it.deleted }.distinctBy { it.group }.sortedBy { it.title } }
    val chosen=routines.find { it.group==group }
    val currencies=remember(routines) { routines.filter { it.financial }.map { it.currency }.distinct().sorted() }
    val preferred=LocalContext.current.options().financeCurrency()
    var selectedCode by rememberSaveable { mutableStateOf("") }
    val code=chosen?.currency ?: selectedCode.takeIf { it in currencies } ?: preferred.takeIf { it in currencies }
        ?: currencies.firstOrNull() ?: preferred
    val checkDay=routines.filter { it.currency==code && it.checkIn && !it.deleted && it.monthDay>0 }
        .maxByOrNull { it.changedAt?:0L }?.monthDay
    val finance=category=="Finance"
    val useCycle=finance && cycle && checkDay!=null
    val window=if(useCycle) cycleEndingBy(today,checkDay,offset) else {
        val end=today-offset*size.toLong()
        Cycle(end-size+1,end)
    }
    val start=window.start
    val end=window.end
    val before=if(useCycle) cycleEndingBy(today,checkDay,offset+1).start else start-size
    val data=key(before,end) {
        val rows by remember { db.history(before-40,end+31) }.collectAsStateWithLifecycle(null)
        remember(byId,rows,locked,finance,code) {
            rows?.let {
                val report=ReportData(byId,it,locked)
                if(finance) report.forCurrency(code) else report
            }
        }
    }
    val currentYear=LocalDate.ofEpochDay(today).year
    fun date(d:Long):String {
        val local=LocalDate.ofEpochDay(d)
        return local.format(DateTimeFormatter.ofPattern(if(local.year==currentYear) "d MMM" else "d MMM yy",locale))
    }
    fun range(a:Long,b:Long)=date(a)+" – "+date(b)
    fun period(days:Int)=if(days==7) "7 days" else "${days/7} weeks"
    fun reset() {
        history=false;gaps=false;weeks=false;allNights=false;correction=""
    }
    fun select(cat:String,id:String="") {
        if((cat=="Finance")!=finance) offset=0
        category=cat;group=id;reset()
    }
    fun openHistory(onlyGaps:Boolean=false) { history=true;gaps=onlyGaps }
    fun back() {
        when {
            history -> reset()
            group.isNotEmpty() -> select(category)
            else -> select("")
        }
    }
    BackHandler(category.isNotEmpty() || history || group.isNotEmpty()) { back() }
    LaunchedEffect(category,group,history,offset,size,cycle) { scroll.scrollTo(0) }
    Row(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(if(history) "History" else "Insights",Modifier.weight(1f).semantics { heading() },
            fontSize=32.sp,fontWeight=FontWeight.Bold,letterSpacing=(-1).sp)
        TextButton({if(history) reset() else openHistory()}) { Text(if(history) "Summary" else "History") }
    }
    @Composable fun Filters(stack:Boolean) {
        val weight=if(stack) Modifier.fillMaxWidth() else null
        @Composable fun PeriodPicker(mod:Modifier) {
            ReportMenu(range(start,end),mod) { close ->
                if(finance && checkDay!=null) DropdownMenuItem(text={Text("Latest cycle · check-in day $checkDay")},onClick={
                    offset=0;cycle=true;close()
                })
                for(n in listOf(7,28,84)) DropdownMenuItem(text={Text(period(n))},onClick={
                    offset=0;size=n;if(finance) cycle=false;close()
                })
                HorizontalDivider()
                DropdownMenuItem(text={Text(if(useCycle) "Previous cycle" else "Previous "+period(size))},onClick={ offset++;close() })
                DropdownMenuItem(text={Text("Later")},enabled=offset>0,onClick={ offset--;close() })
                if(offset>0) DropdownMenuItem(text={Text("Latest")},onClick={ offset=0;close() })
            }
        }
        @Composable fun CategoryPicker(mod:Modifier) {
            ReportMenu(chosen?.title?:category.ifBlank { "All tasks" },mod) { close ->
                DropdownMenuItem(text={Text("All tasks")},onClick={select("");close()})
                types.forEach { cat ->
                    DropdownMenuItem(text={Text(cat)},onClick={select(cat);close()})
                }
                if(routines.isNotEmpty()) HorizontalDivider()
                routines.filter { category.isEmpty() || it.category==category }.forEach { r ->
                    DropdownMenuItem(text={Text(r.title+(if(r.financial && currencies.size>1) " · ${r.currency}" else "")+if(r.deleted) " · Deleted" else "")},
                        onClick={select(r.category,r.group);close()})
                }
            }
        }
        if(weight!=null) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { PeriodPicker(weight);CategoryPicker(weight) }
        else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            PeriodPicker(Modifier.weight(1.15f));CategoryPicker(Modifier.weight(1f))
        }
    }
    Filters(LocalDensity.current.fontScale>1.25f)
    if(finance && locked) {
        GroupTitle("Financial details are locked")
        UnlockFinance()
        return
    }
    if(finance && group.isEmpty() && currencies.size>1) {
        Spacer(Modifier.height(8.dp))
        ReportMenu("Currency · $code",Modifier.fillMaxWidth()) { close ->
            currencies.forEach { option ->
                DropdownMenuItem(text={Text(option)},onClick={
                    selectedCode=option
                    offset=0
                    correction=""
                    close()
                })
            }
        }
    }
    if(data==null) { LinearProgressIndicator(Modifier.fillMaxWidth());return }
    val included=data.inRange(start,end,category,group)
    val eligible=data.eligible(included)
    val previous=data.eligible(data.inRange(before,start-1,category,group))
    val count=eligible.countDone()
    val old=previous.countDone()
    val duration=if(useCycle) "cycle" else period(size)
    val names=routines.associateBy { it.group }
    fun openRoutine(id:String) {
        val r=names[id] ?: return
        select(r.category,id)
    }
    @Composable fun RoutineScores(title:String) {
        val grouped=data.routineRows(eligible)
        if(grouped.isNotEmpty()) Breakdown(title) {
            grouped.entries.sortedBy { names[it.key]?.minute }.forEachIndexed { i,(id,list) ->
                if(i>0) HorizontalDivider()
                val result=list.countDone()
                Figure(names[id]?.title?:list.first().label?:"Deleted task","${result.percent}%",result.fraction) { openRoutine(id) }
            }
        }
    }
    @Composable fun Weekly() {
        val periods=(start..end step 7).toList()
        Breakdown("Weekly breakdown") {
            periods.forEachIndexed { i,d ->
                if(i>0) HorizontalDivider()
                val stop=minOf(d+6,end)
                val result=eligible.filter { it.date in d..stop }.countDone()
                Figure(range(d,stop),result.percent?.let { "$it%" }?:"—",if(result.total==0) "" else result.fraction)
            }
        }
    }
    val overview=category.isEmpty()
    val single=group.isNotEmpty()
    val isSleep=category=="Sleep" && !single
    val isFitness=category=="Fitness" && !single
    if(!history) {
        when {
            finance && !single -> FinanceReport(data,code,window,useCycle,::date,{ correction=it }) { openHistory() }
            isSleep -> {
                val pairs=nights(data.rows,byId)
                val current=pairs.filter { it.wakeDay in start..end }
                val last=pairs.filter { it.wakeDay in before until start }
                val avg=current.map { it.elapsed }.average()
                val change=if(current.size>=3 && last.size>=3) {
                    val diff=((avg-last.map { it.elapsed }.average())/MINUTE).toLong()
                    when {
                        diff==0L -> " · Same as the previous $duration"
                        else -> " · ${kotlin.math.abs(diff)} min ${if(diff>0) "longer" else "shorter"} than the previous $duration"
                    }
                } else ""
                if(current.isEmpty()) Metric("Bedtime to wake-up","No paired nights yet","Mark both Bedtime and Wake up as done to see the time between them.")
                else Metric("Bedtime to wake-up · Average",durationText(avg.toLong()),
                    "${current.size} paired night"+if(current.size==1) "" else "s"+change)
                RoutineScores("Task completion")
                Caption("Based on when you marked both reminders done. Actual sleep may differ.",Modifier.padding(top=8.dp))
                val wakes=included.filter { (it.sleepRole?:SleepRole.legacy(it.label?:byId[it.task]?.title))==SleepRole.WAKE }
                    .sortedByDescending { it.date }
                if(wakes.isNotEmpty()) {
                    Breakdown("Recent nights") {
                        (if(allNights) wakes else wakes.take(3)).forEachIndexed { index,w ->
                            if(index>0) HorizontalDivider()
                            val pair=current.find { it.wakeDay==w.date }
                            Figure(date(w.date),if(w.result!=Result.DONE) w.result!!.display()
                                else pair?.let { durationText(it.elapsed) }?:"No matching bedtime") { correction=w.key }
                        }
                    }
                    if(wakes.size>3) ReportLink(if(allNights) "Show less" else "All nights") { allNights=!allNights }
                }
                AndroidSleepInsights(start,end,allNights)
            }
            count.total==0 -> Metric("Task completion","No results yet","Try another date range or check back after your next reminder.")
            isFitness -> {
                val delta=count.done-old.done
                val change=if(old.total==0) "" else when {
                    delta==0 -> " · Same number as the previous $duration"
                    else -> " · ${kotlin.math.abs(delta)} ${if(delta>0) "more" else "fewer"} than the previous $duration"
                }
                Metric("Completed sessions",count.fraction,"${count.percent}% completed"+change)
                RoutineScores("By activity")
                if(size>7) Weekly()
            }
            else -> {
                val title=when {
                    single -> chosen?.title?:"Task"
                    overview -> "All categories"
                    category=="Nutrition" -> "Meal reminders"
                    else -> "Personal tasks"
                }
                Metric(title,"${count.percent}% completed",count.fraction+" done"+
                    (old.percent?.let { " · $it% in the previous $duration" }?:""))
                if(overview) {
                    Breakdown("By category") {
                        val categories=eligible.groupBy { byId.getValue(it.task).category }
                        types.filter { it in categories }.forEachIndexed { index,cat ->
                            if(index>0) HorizontalDivider()
                            val result=categories.getValue(cat).countDone()
                            Figure(cat,"${result.percent}%",result.fraction) { select(cat) }
                        }
                    }
                    Caption("Excludes monthly check-ins, reminders in Flexible mode and alerts Helm couldn’t send.",Modifier.padding(top=10.dp))
                } else if(!single) {
                    RoutineScores(if(category=="Nutrition") "By meal" else "By task")
                    data.observation(eligible)?.let { (id,note) ->
                        GroupTitle(names[id]?.title?:"Pattern")
                        Caption(note)
                        ReportLink("Review reminders") { openRoutine(id);openHistory() }
                    }
                } else {
                    if(category=="Fitness") Figure("Sessions per week",String.format(locale,"%.1f",count.done*7.0/size))
                    if(chosen?.payment==true) Figure("Recorded payments",included.sumOf { it.paidAmount?:0L }.asAmount(code))
                }
            }
        }
        if(!isFitness && (!finance || single) && count.total>0 && size>7) {
            if(weeks) Weekly()
            ReportLink(if(weeks) "Hide weekly breakdown" else "Weekly breakdown") { weeks=!weeks }
        }
        if(count.done<count.total) ReportLink("Skipped or unanswered · ${count.total-count.done}") { openHistory(true) }
        if(locked && overview && tasks.any { it.financial }) { Caption("Financial reminders are hidden.");UnlockFinance() }
        if(included.any { it.flexible==true }) Caption("${included.count { it.flexible==true }} in Flexible mode · excluded from completion rate")
    }
    if(history || single) {
        if(history) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton({offset++}) { Text("Earlier") }
                TextButton({offset=0},enabled=offset>0) { Text("Latest") }
                TextButton({offset--},enabled=offset>0) { Text("Later") }
            }
        }
        val list=(if(gaps) eligible.filter { it.result!=Result.DONE } else included)
            .sortedByDescending { it.date*1440+it.minuteOf(byId.getValue(it.task)) }
        GroupTitle(if(gaps) "Skipped or unanswered" else "Recent reminders")
        if(list.isEmpty()) Caption("No reminders match these filters. Try another date range or task.")
        var visible by remember(start,end,category,group,history,gaps) { mutableIntStateOf(30) }
        val limit=if(history) visible else 5
        for(o in list.take(limit)) {
            val r=byId.getValue(o.task)
            ItemRow(o.label?:r.title,date(o.date)+" · "+o.result!!.display(),clock(o.minuteOf(r))) { correction=o.key }
        }
        if(list.size>limit) ReportLink(if(history) "Show more" else "View history") {
            if(history) visible+=30 else openHistory()
        }
        if(gaps) ReportLink("All reminders") { gaps=false }
        if(history && locked && overview && tasks.any { it.financial }) UnlockFinance()
    }
    val event=data.rows.find { it.key==correction }
    if(event!=null) byId[event.task]?.let { r ->
        key(event.key) { OccurrenceSheet(r,event) { correction="" } }
    }
}

@Composable private fun FinanceReport(data:ReportData,code:String,window:Cycle,cycle:Boolean,date:(Long)->String,
                                     correct:(String)->Unit,history:()->Unit) {
    val events=data.inRange(window.start,window.end,"Finance")
    // Use the scheduled cycle for a moved check-in. Never apply the current plan to an old balance.
    val checks=data.rows.filter { data.byId[it.task]?.checkIn==true && it.result!=null }
    val monthly=checks.filter { (if(cycle) it.day else it.date) in window.start..window.end }
        .sortedByDescending { it.day }
    val latest=monthly.firstOrNull()
    val cash=latest?.position
    val previous=checks.filter { it.position!=null && it.day<(latest?.day?:window.start) &&
        data.byId[it.task]?.group==latest?.let { o -> data.byId[o.task]?.group } }.maxByOrNull { it.day }
    if(cash==null) {
        Metric("Adjusted balance","No check-in","No balance recorded for these dates.")
    } else {
        val change=previous?.position?.let { cash-it }
        val note=when {
            change==null -> "Bank balance minus short-term debt."
            change==0L -> "Unchanged since "+date(previous.date)
            else -> kotlin.math.abs(change).asAmount(code)+(if(change>0) " higher" else " lower")+" than "+date(previous.date)
        }
        Metric("Adjusted balance on "+date(latest.date),cash.asAmount(code),note)
        fun amount(old:Long?,now:Long?):String =
            (old?.let { it.asAmount(code).removeSuffix(" $code")+" → " }?:"")+(now?.asAmount(code)?:"—")
        Breakdown(if(previous==null) "Balance" else "Previous → current") {
            Figure("Bank balance",amount(previous?.balance,latest.balance))
            HorizontalDivider()
            Figure("Short-term debt",amount(previous?.borrowed,latest.borrowed))
        }
        if(previous!=null) Caption("Bank balance minus short-term debt.",Modifier.padding(top=8.dp))
    }
    val payments=events.mapNotNull { it.paidAmount }
    val share=if(cycle && monthly.size==1 && latest?.day==window.end &&
        (latest.cycleStart==null || latest.cycleStart==window.start))
        shareOfIncome(payments.sum(),latest.received) else null
    Breakdown("Bills and instalments") {
        Figure(if(payments.size==1) "1 payment recorded" else "${payments.size} payments recorded",
            payments.sum().asAmount(code),action=history)
        if(share!=null) {
            HorizontalDivider()
            Figure("Share of income",share)
        }
    }
    if(share!=null) Caption("Based on "+latest?.received?.asAmount(code)+" received this cycle.",Modifier.padding(top=8.dp))
    if(monthly.size>1) {
        GroupTitle("Check-ins")
        monthly.forEach { o -> Figure(date(o.date),o.position?.asAmount(code)?:o.result!!.display()) { correct(o.key) } }
    } else if(latest!=null) ReportLink(if(cash==null) "Add balance" else "Review check-in") { correct(latest.key) }
    else if(data.byId.values.none { it.checkIn && !it.deleted && it.incomplete==null && !it.historyOnly }) {
        Caption("Add a monthly check-in under Tasks to track balances.",Modifier.padding(top=8.dp))
    }
}
