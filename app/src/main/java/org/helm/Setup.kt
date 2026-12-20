package org.helm

import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import java.time.*
import java.util.UUID
import org.json.JSONObject

internal data class Suggestion(val type:String, val label:String, val time:Int) {
    fun draft(p:SharedPreferences, previous:Routine?):Routine {
        val isCheck=type=="Finance"
        val minute=p.getInt("setup.time.$label",time)
        val day=if(isCheck) p.getInt("setup.day",0) else 0
        val count=previous?.attempts ?: if(p.getBoolean("repeat",true)) p.getInt("attempts",3) else 1
        return Routine(label,type,minute.coerceAtLeast(0),LocalDate.now().toEpochDay(),
            activityType=titleKind(type,label),currency=if(isCheck) p.financeCurrency() else DEFAULT_CURRENCY,
            sleepRole=if(type=="Sleep") SleepRole.legacy(label) else null,
            monthDay=day,attempts=count,interval=previous?.interval?:p.getInt("interval",5),
            weekdays=if(type=="Fitness") p.getInt("setup.mask",21) else 0,
            incomplete=when {
                isCheck && day==0 -> "Set date"
                minute<0 -> "Set time"
                else -> null
            },
            guide=when {
                type=="Nutrition" && p.getBoolean("setup.meals",false) -> "Meal"
                type=="Fitness" && p.getBoolean("setup.fitness",false) -> p.getString("setup.goal","General fitness")
                else -> null
            },
            prepMinutes=if(type=="Nutrition" && p.getBoolean("setup.prep",false)) 30 else null)
    }
}

internal val suggestions=listOf(
    Suggestion("Sleep","Wake up",420),Suggestion("Sleep","Bedtime",1380),
    Suggestion("Nutrition","Breakfast",480),Suggestion("Nutrition","Lunch",780),
    Suggestion("Nutrition","Dinner",1200),Suggestion("Fitness","Workout",-1),
    Suggestion("Finance","Monthly check-in",600),Suggestion("Other","Plan tomorrow",1260)
)

internal fun Routine.matchesSuggestion(s:Suggestion) = !deleted && category==s.type &&
    (title.equals(s.label,true) || effectiveRole?.label==s.label || checkIn && s.type=="Finance" && s.label=="Monthly check-in")

internal fun Records.addSuggestions(drafts:List<Routine>,now:LocalDateTime=LocalDateTime.now()) {
    val existing=allTasks().toMutableList()
    for (r in drafts) {
        if(existing.any { it.id==r.id || !r.payment && it.matchesSuggestion(Suggestion(r.category,r.title,r.minute)) }) continue
        val saved=if(r.incomplete==null) r.activate(now) else r
        save(saved.copy(changedAt=System.currentTimeMillis()))
        existing.add(saved)
    }
}

private const val SETUP_BILL_PREFIX="setup.bill."

internal fun SharedPreferences.setupBills():List<Routine> =
    all.keys.filter { it.startsWith(SETUP_BILL_PREFIX) }.mapNotNull { key ->
        runCatching {
            val row=JSONObject(checkNotNull(getString(key,null)))
            Routine(row.getString("title"),"Finance",row.getInt("minute"),LocalDate.now().toEpochDay(),
                currency=row.optString("currency",DEFAULT_CURRENCY),monthDay=row.getInt("monthDay"),amount=row.getLong("amount"),payment=true,
                installments=row.optInt("installments").takeIf { it>0 },
                principal=row.optLong("principal").takeIf { it>0 },
                id=key.removePrefix(SETUP_BILL_PREFIX),attempts=row.getInt("attempts"),
                interval=row.getInt("interval"))
        }.getOrNull()
    }.sortedBy { it.title }

internal fun SharedPreferences.stageSetupBill(bill:Routine) {
    val row=JSONObject().put("title",bill.title).put("minute",bill.minute)
        .put("monthDay",bill.monthDay).put("amount",bill.amount).put("installments",bill.installments)
        .put("currency",bill.currency).put("principal",bill.principal).put("attempts",bill.attempts).put("interval",bill.interval)
    edit { putString(SETUP_BILL_PREFIX+bill.id,row.toString()) }
}

@Composable internal fun Primary(label:String,enabled:Boolean=true,click:()->Unit) {
    Button(click,Modifier.fillMaxWidth().heightIn(min=50.dp),enabled=enabled,shape=shape) { Text(label) }
}

@Composable private fun Check(label:String,checked:Boolean,hint:String?=null,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(checked,role=Role.Checkbox,onValueChange=change)
        .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Checkbox(checked,null)
        Column(Modifier.weight(1f).padding(start=12.dp)) {
            Text(label,fontWeight=FontWeight.Medium)
            if(hint!=null) Note(hint)
        }
    }
}

@Composable internal fun Setup(tasks:List<Routine>,version:Int,minimum:Dp,restore:()->Unit,finish:(Boolean)->Unit) {
    val c=LocalContext.current
    val chooseTime=rememberTimeChooser()
    val p=c.options()
    val step=remember(version) { p.getInt("setup.step",0) }
    var saving by remember { mutableStateOf(false) }
    var editingBill by rememberSaveable { mutableStateOf<String?>(null) }
    var removeBill by rememberSaveable { mutableStateOf<String?>(null) }
    fun stepTo(n:Int) { if(!saving) p.edit { putInt("setup.step",n) } }
    val categories=types.filter { it!="Finance" || Build.VERSION.SDK_INT>=30 }
    val chosen=categories.filter { p.getBoolean("setup.$it",false) }
    val possible=suggestions.filter { s -> s.type in chosen && tasks.none { it.matchesSuggestion(s) } }
    val picked=possible.filter { p.getBoolean("setup.use.${it.label}",true) }
    val finance="Finance" in chosen
    val bills=remember(version) { p.setupBills() }
    val drafts=picked.map { s ->
        s.draft(p,tasks.filter { it.category==s.type }.maxByOrNull { it.changedAt?:0L })
    }+if(finance) bills else emptyList()
    val meal=picked.any { it.type=="Nutrition" }
    val workout=picked.any { it.type=="Fitness" }
    val optional=meal || workout || finance
    val ready=drafts.count { it.incomplete==null }
    fun previous() {
        if(editingBill!=null) editingBill=null
        else if(step==0) finish(false)
        else stepTo(if(step==4 && !optional) 2 else step-1)
    }
    BackHandler { if(!saving) previous() }
    val access=LocalFinancialAccess.current
    val scroll=key(step,editingBill) { rememberScrollState() }
    if(editingBill!=null && step==3) {
        val original=bills.firstOrNull { it.id==editingBill }
        Column(Modifier.fillMaxSize()
            .padding(horizontal=edge,vertical=12.dp)) {
            if(access.locked) {
                TextButton(::previous) { Text("Back") }
                UnlockFinance()
            } else key(editingBill) {
                val last=(bills+tasks.filter { it.payment }).maxByOrNull { it.changedAt?:0L }
                Editor("Finance",listOfNotNull(original),last,false,::previous,setupBill=true) { bill,times,again,_ ->
                    p.stageSetupBill(bill.copy(id=original?.id?:UUID.randomUUID().toString(),minute=times.single()))
                    editingBill=if(again) UUID.randomUUID().toString() else null
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min=minimum).padding(horizontal=edge,vertical=12.dp)) {
        if(step in 1..3) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(::previous) { Text("Back") }
            TextButton({finish(false)}) { Text("Skip setup") }
        }
        if(step==4) TextButton(::previous,enabled=!saving) { Text("Back") }
        if(step!=0) {
            val title=listOf("","What would you like reminders for?","Suggested tasks","Optional settings","Review your tasks")[step]
            Text(title,Modifier.padding(vertical=14.dp).semantics { heading() },
                fontSize=23.sp,lineHeight=29.sp,fontWeight=FontWeight.SemiBold)
        }
        when(step) {
            0 -> {
                Spacer(Modifier.weight(1f))
                Icon(painterResource(R.drawable.mark),null,Modifier.align(Alignment.CenterHorizontally).size(80.dp))
                Text(androidx.compose.ui.res.stringResource(R.string.app_name),Modifier.align(Alignment.CenterHorizontally).padding(vertical=16.dp),
                    fontWeight=FontWeight.SemiBold,fontSize=28.sp)
                Spacer(Modifier.weight(1f))
                Primary("Set up Helm") { stepTo(1) }
                TextButton(restore,Modifier.fillMaxWidth()) { Text("Restore from backup") }
            }
            1 -> {
                val hints=listOf("Bedtime and wake-up","Meals and prep","Workouts",
                    "Bills and monthly check-ins","Personal tasks")
                categories.forEach { name ->
                    Check(name,name in chosen,hints[types.indexOf(name)]) { p.edit { putBoolean("setup.$name",it) } }
                }
                Spacer(Modifier.weight(1f))
                Primary("See suggestions",chosen.isNotEmpty()) { stepTo(2) }
            }
            2 -> {
                if(possible.size<suggestions.count { it.type in chosen })
                    Note("Your existing tasks won’t change.")
                chosen.forEach { name ->
                    val group=possible.filter { it.type==name }
                    if(group.isNotEmpty()) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { Note(name) }
                            if(group.first()==possible.first()) TextButton({
                                p.edit { possible.forEach { putBoolean("setup.use.${it.label}",picked.isEmpty()) } }
                            }) { Text(if(picked.isEmpty()) "Select all" else "Deselect all") }
                        }
                        group.forEach { s ->
                            val key="setup.time.${s.label}"
                            val minute=p.getInt(key,s.time)
                            val day=p.getInt("setup.day",0)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    Check(s.label,s in picked) { p.edit { putBoolean("setup.use.${s.label}",it) } }
                                }
                                if(name=="Finance") TextButton({
                                    val today=LocalDate.now()
                                    chooseDate(c,today) { date -> p.edit { putInt("setup.day",date.dayOfMonth) } }
                                }) { Text(if(day==0) "Set date" else "Day $day") }
                                if(name!="Finance" || day>0) TextButton({
                                    chooseTime(s.label,minute) { p.edit { putInt(key,it) } }
                                }) { Text(if(minute<0) "Set time" else clock(minute)) }
                            }
                            if(name=="Fitness" && s in picked) {
                                WeekdayPicker(p.getInt("setup.mask",21)) { p.edit { putInt("setup.mask",it) } }
                            }
                            if(name=="Finance" && s in picked && day>28) Note("Monthly on day $day, or the last day of a shorter month.")
                        }
                        HorizontalDivider()
                    }
                }
                Spacer(Modifier.weight(1f))
                Primary("Continue") { stepTo(if(optional) 3 else 4) }
            }
            3 -> {
                if(meal) {
                    Toggle("Meal suggestions",p.getBoolean("setup.meals",false)) { p.edit { putBoolean("setup.meals",it) } }
                    if(p.getBoolean("setup.meals",false)) MealSettingsLink()
                    Toggle("Meal prep reminders",p.getBoolean("setup.prep",false)) { p.edit { putBoolean("setup.prep",it) } }
                    if(p.getBoolean("setup.prep",false)) Note("Get a reminder 30 minutes before each meal. You can change this later in Tasks.")
                }
                if(workout) {
                    Toggle("Workout suggestions",p.getBoolean("setup.fitness",false)) { p.edit { putBoolean("setup.fitness",it) } }
                    if(p.getBoolean("setup.fitness",false)) Choice("Goal",p.getString("setup.goal",goals.first())!!,goals) {
                        p.edit { putString("setup.goal",it) }
                    }
                }
                if(finance) {
                    Section("Bills and instalments")
                    if(access.locked) UnlockFinance() else {
                        var plan by rememberSaveable { mutableStateOf(false) }
                        val code=p.financeCurrency()
                        CurrencyPicker(code) { p.edit { putString(FINANCE_CURRENCY,it) } }
                        Entry("Regular income",p.getString(planKey("income",code),"")?.takeIf { it.isNotBlank() }?.plus(" $code")?:"Optional") { plan=true }
                        if(plan) AlertDialog(onDismissRequest={plan=false},title={Text("Monthly plan")},
                            text={Column(Modifier.verticalScroll(rememberScrollState())) { MonthlyPlan(tasks+bills,showCurrency=false) }},
                            confirmButton={ TextButton({ plan=false }) { Text("Close") } })
                        for(bill in bills) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    Entry(bill.title,"${bill.currency} · Day ${bill.monthDay} · ${clock(bill.minute)}") { editingBill=bill.id }
                                }
                                TextButton({removeBill=bill.id}) { Text("Remove") }
                            }
                        }
                        Entry("Add a bill or loan","+") { editingBill=UUID.randomUUID().toString() }
                        Note("You can also add bills later in Tasks.")
                    }
                }
                Spacer(Modifier.weight(1f))
                Primary("Review tasks") { stepTo(4) }
            }
            4 -> {
                Text(when(ready) { 0 -> "No tasks ready yet"; 1 -> "1 task ready"; else -> "$ready tasks ready" },fontSize=20.sp,fontWeight=FontWeight.Medium)
                if(finance && bills.isNotEmpty()) {
                    Entry("Bills and instalments","${bills.size} ready") { stepTo(3) }
                }
                if(ready<drafts.size) {
                    Note("Still missing a time or date · ${drafts.size-ready}")
                    Note("You can add these details later in Tasks.")
                }
                HorizontalDivider(Modifier.padding(top=16.dp))
                var expanded by rememberSaveable { mutableStateOf(false) }
                val repeat=p.getBoolean("repeat",true)
                val summary=if(repeat) "${p.getInt("attempts",3)} alerts · ${p.getInt("interval",5)} min apart" else "One alert"
                Entry("Default alerts",summary) { expanded=!expanded }
                if(expanded) {
                    Toggle("Repeat notifications",repeat) { p.edit { putBoolean("repeat",it) } }
                    if(repeat) {
                        NumberOption("Total alerts",p.getInt("attempts",3),2..99,"") { p.edit { putInt("attempts",it) } }
                        NumberOption("Time between alerts",p.getInt("interval",5),1..1440," min") { p.edit { putInt("interval",it) } }
                    }
                    if(repeat) Note("The total includes the first alert.")
                    if(tasks.isNotEmpty()) Note("New tasks use the last alert settings saved in their category.")
                }
                Entry("Change selection","›",!saving) { stepTo(2) }
                Spacer(Modifier.weight(1f))
                Primary(if(saving) "Saving…" else if(drafts.isNotEmpty()) "Save tasks" else "Finish setup",!saving) {
                    saving=true
                    var ok=false
                    Delivery.run(c,committed={ok=true},finished={
                        Handler(Looper.getMainLooper()).post {
                            saving=false
                            if(ok) {
                                p.edit { p.all.keys.filter { it.startsWith("setup.") }.forEach { remove(it) } }
                                finish(ready>0)
                            }
                        }
                    }) { it.addSuggestions(drafts) }
                }
            }
        }
        if(step==0 || step==4) TextButton({finish(false)},Modifier.fillMaxWidth(),enabled=!saving) { Text("Skip setup") }
    }
    bills.firstOrNull { it.id==removeBill && !access.locked }?.let { bill ->
        AlertDialog(onDismissRequest={removeBill=null},title={Text("Remove ${bill.title} from setup?")},
            confirmButton={TextButton({
                p.edit { remove(SETUP_BILL_PREFIX+bill.id) }
                removeBill=null
            }) { Text("Remove") }},
            dismissButton={TextButton({removeBill=null}) { Text("Cancel") }})
    }

}
