package org.helm

import android.os.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.*

@Composable internal fun TaskGroups(tasks:List<Routine>,version:Int,add:()->Unit,edit:(Routine)->Unit) {
    val prefs=LocalContext.current.options()
    val db=Delivery.database(LocalContext.current).records()
    val counts by remember { db.paymentCounts() }.collectAsStateWithLifecycle(emptyList())
    val active=tasks.filterNot { it.deleted }
    val format=LocalClock.current
    if(active.isEmpty()) QuietPanel("No tasks yet","Choose something you do regularly and set a reminder.") {
        Primary("Add a task",click=add)
    }
    types.forEach { name ->
        val group=active.filter { it.category==name }.sortedBy { it.minute }.groupBy { it.group }
        if(group.isNotEmpty()) {
            val expanded=prefs.getBoolean("expand.$name",true)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.Button) {
                prefs.edit { putBoolean("expand.$name",!expanded) }
            }.semantics { stateDescription=if(expanded) "Expanded" else "Collapsed" },
                verticalAlignment=Alignment.CenterVertically) {
                Text(name,Modifier.weight(1f).semantics { heading() },fontSize=18.sp,fontWeight=FontWeight.Bold)
                Caption("${group.size} "+if(group.size==1) "task" else "tasks")
                Chevron(expanded)
            }
            if(expanded) Column(Modifier.fillMaxWidth().background(subtle,panel).padding(horizontal=14.dp)) {
                if(name=="Finance" && LocalFinancialAccess.current.locked) UnlockFinance()
                else group.values.forEachIndexed { index,slots ->
                    val first=slots.first()
                    val info=mutableListOf(first.frequency(LocalLocale.current.platformLocale))
                    first.effectiveRole?.label?.takeUnless { it==first.title }?.let { info.add(it) }
                    first.prepMinutes?.let { info.add("Prep $it min before") }
                    if(first.category=="Fitness") first.guide?.let { info.add(it) }
                    first.installments?.let { total ->
                        val paid=counts.find { it.task==first.id }?.total?:0
                        info.add(if(paid>=total) "All instalments recorded · reminders stopped" else "$paid of $total instalments recorded")
                    }
                    ItemRow(first.title,if(first.incomplete==null) info.joinToString(" · ") else "Finish setup",
                        first.incomplete ?: slots.joinToString("\n") { format.atMinute(it.minute) },
                        divider=index<group.size-1) { edit(first) }
                }
            }
        }
    }
}

@Composable private fun PickerField(label:String,value:String,click:()->Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=6.dp).clip(shape).clickable(role=Role.Button,onClick=click)
        .background(subtle).border(1.dp,MaterialTheme.colorScheme.outlineVariant,shape)
        .padding(horizontal=12.dp,vertical=9.dp)) {
        Caption(label)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(value,Modifier.weight(1f),fontWeight=FontWeight.Medium,lineHeight=21.sp)
            Text("⌄",Modifier.clearAndSetSemantics {},fontSize=14.sp)
        }
    }
}

@Composable private fun PickerMenu(label:String,selected:String,options:List<String>,select:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PickerField(label,selected) { open=true }
        DropdownMenu(open,{open=false}) {
            for(option in options) DropdownMenuItem({ Text(option) },{ open=false; select(option) })
        }
    }
}

@Composable private fun TemplateChoice(label:String,options:List<String>,current:String,choose:(String)->Unit) {
    Caption(label,Modifier.padding(top=8.dp,bottom=4.dp))
    Row(Modifier.fillMaxWidth().selectableGroup().background(subtle,shape).padding(3.dp)) {
        options.forEach { option ->
            val selected=option==current
            val colors=MaterialTheme.colorScheme
            Box(Modifier.weight(1f).clip(shape).background(if(selected) colors.primary else Color.Transparent)
                .selectable(selected,role=Role.RadioButton) { choose(option) }
                .heightIn(min=48.dp).padding(6.dp),contentAlignment=Alignment.Center) {
                Text(option,fontSize=14.sp,fontWeight=FontWeight.SemiBold,
                    color=if(selected) colors.onPrimary else colors.onSurface)
            }
        }
    }
}

@Composable internal fun Editor(initialCategory:String,old:List<Routine>,last:Routine?,submitting:Boolean,back:()->Unit,
                                 scheduledDay:Long?=null,cancelChange:(()->Unit)?=null,editLater:(()->Unit)?=null,
                                 editingChange:Boolean=false,setupBill:Boolean=false,allTasks:List<Routine> = emptyList(),save:(Routine,List<Int>,Boolean,LocalDate?)->Unit) {
    val c=LocalContext.current
    val chooseTime=rememberTimeChooser()
    val prefs=c.options()
    val existing=old.minByOrNull { it.minute }
    var code by rememberSaveable { mutableStateOf(existing?.currency ?: prefs.financeCurrency()) }
    var category by rememberSaveable { mutableStateOf(initialCategory) }
    val defaults=existing ?: if(category==initialCategory) last else
        allTasks.filter { it.category==category }.maxByOrNull { it.changedAt ?: 0L }
    val finance=category=="Finance"
    val sleep=category=="Sleep"
    var role by rememberSaveable { mutableStateOf(existing?.effectiveRole?:SleepRole.BEDTIME) }
    var monthly by rememberSaveable { mutableStateOf(existing?.checkIn==true) }
    val checkIn=finance && monthly
    val bill=finance && !monthly
    var suggestions by rememberSaveable { mutableStateOf(existing?.category=="Nutrition" && existing.guide!=null) }
    var workout by rememberSaveable { mutableStateOf(existing?.category=="Fitness" && existing.guide!=null) }
    var goal by rememberSaveable { mutableStateOf(existing?.guide?.takeIf { it in goals }?:goals.first()) }
    var principal by rememberSaveable { mutableStateOf(existing?.principal?.asInput(code).orEmpty()) }
    var installments by rememberSaveable { mutableStateOf(existing?.installments?.toString().orEmpty()) }
    val name=when(category) {
        "Sleep" -> "sleep reminder"
        "Nutrition" -> "meal"
        "Fitness" -> "workout"
        "Finance" -> "financial reminder"
        else -> "task"
    }
    var kind by rememberSaveable { mutableStateOf(existing?.activityType ?: existing?.let { titleKind(it.category,it.title) }) }
    var title by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var autoTitle by rememberSaveable { mutableStateOf(title.isBlank() || title==existing?.effectiveRole?.label ||
        existing?.checkIn==true && title=="Monthly check-in") }
    val fallback=when { sleep->role.label; checkIn->"Monthly check-in"; else->"" }
    val displayTitle=if(autoTitle) fallback else title
    val finalTitle=displayTitle.trim().ifBlank { fallback }
    var times by rememberSaveable { mutableStateOf(old.filter { it.incomplete!="Set time" }.map { it.minute }.sorted().toIntArray()) }
    var mode by rememberSaveable { mutableIntStateOf(when {
        existing==null -> 0
        existing.weekdays!=0 -> 1
        existing.every>1 -> 2
        else -> 0
    }) }
    var mask by rememberSaveable { mutableIntStateOf(existing?.weekdays?:0) }
    var days by rememberSaveable { mutableStateOf(existing?.every?.takeIf { it>1 }?.toString()?:"2") }
    var monthDay by rememberSaveable { mutableIntStateOf(existing?.monthDay?:LocalDate.now().dayOfMonth) }
    var amount by rememberSaveable { mutableStateOf(existing?.amount?.asInput(code).orEmpty()) }
    var alertOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val alerts=alertOverride ?: defaults?.let { it.attempts>1 } ?: prefs.getBoolean("repeat",true)
    var more by rememberSaveable { mutableStateOf(false) }
    var countOverride by rememberSaveable { mutableStateOf<Int?>(null) }
    val count=countOverride ?: defaults?.attempts?.takeIf { it>1 } ?: prefs.getInt("attempts",3)
    var intervalOverride by rememberSaveable { mutableStateOf<Int?>(null) }
    val interval=intervalOverride ?: defaults?.interval ?: prefs.getInt("interval",5)
    var prep by rememberSaveable { mutableIntStateOf(existing?.prepMinutes?:0) }
    var duplicate by remember { mutableStateOf(false) }
    val loanOK=(principal.isBlank() || paidMinorUnits(principal,code)!=null) &&
        (installments.isBlank() || (installments.toIntOrNull()?:0) in 1..1200)
    var start by rememberSaveable { mutableLongStateOf(scheduledDay?:LocalDate.now().plusDays(1).toEpochDay()) }
    val effective=LocalDate.ofEpochDay(start)
    val issue=when {
        editingChange && effective<=LocalDate.now() -> "Choose a start date after today."
        finalTitle.isBlank() -> "Give this task a title."
        times.isEmpty() -> "Choose a reminder time."
        finance && times.size>1 -> "Choose just one time for this financial reminder."
        finance && monthDay==0 -> "Choose a day of the month."
        bill && paidMinorUnits(amount,code)==null -> "Enter an amount above 0. ${precisionHint(code)}"
        bill && !loanOK -> "Open More and check the loan amount and instalments."
        !finance && mode==1 && mask==0 -> "Select at least one day of the week."
        !finance && mode==2 && (days.toIntOrNull()?:0) !in 2..9999 -> "Enter a number of days from 2 to 9,999."
        else -> null
    }
    var showError by rememberSaveable { mutableStateOf(false) }
    val locked=finance && LocalFinancialAccess.current.locked
    fun commit(again:Boolean) {
        if(submitting || locked) return
        if(issue!=null) { showError=true; return }
        val draft=Routine(finalTitle,category,times.first(),LocalDate.now().toEpochDay(),
            every=if(!finance && mode==2) days.toInt() else 1,weekdays=if(!finance && mode==1) mask else 0,
            attempts=if(alerts) count else 1,interval=interval,
            currency=if(finance) code else DEFAULT_CURRENCY,
            monthDay=if(finance) monthDay else 0,payment=bill,amount=if(bill) paidMinorUnits(amount,code) else null,
            prepMinutes=prep.takeIf { category=="Nutrition" && it>0 },
            sleepRole=role.takeIf { sleep },
            activityType=titleKind(category,finalTitle) ?: kind?.takeIf { it in titleOptions[category].orEmpty() },
            guide=when {
                category=="Fitness" && workout -> goal
                category=="Nutrition" && suggestions -> "Meal"
                else -> null
            },
            principal=if(bill) paidMinorUnits(principal,code) else null,
            installments=if(bill) installments.toIntOrNull() else null)
        save(draft,times.toList(),again,effective.takeIf { editingChange })
    }
    Column(Modifier.fillMaxWidth().imePadding()) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(if(editingChange) "Schedule a change" else (if(existing==null) "New " else "Edit ")+name,Modifier.weight(1f)
                .semantics { heading() },fontSize=22.sp,lineHeight=27.sp,fontWeight=FontWeight.Bold)
            IconButton(back,enabled=!submitting) { Text("×",Modifier.semantics { contentDescription="Close editor" },fontSize=24.sp) }
        }
        if(locked) {
            UnlockFinance()
            return@Column
        }
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(vertical=6.dp)) {
            if(editingChange) {
                val min=LocalDate.now().plusDays(1)
                val format=DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalLocale.current.platformLocale)
                Entry("Starts",effective.format(format)) { chooseDate(c,maxOf(min,effective),min) { start=it.toEpochDay() } }
                Note("Your current schedule stays in place until then.")
            }
            if(existing==null && !setupBill) {
                PickerMenu("Category",category,types.filter { it!="Finance" || Build.VERSION.SDK_INT>=30 }) { chosen ->
                    if(chosen!=category) {
                        if(chosen=="Sleep" && !autoTitle) SleepRole.legacy(title.trim())?.let { role=it; autoTitle=true }
                        kind=titleKind(chosen,title)
                        category=chosen
                        showError=false
                    }
                }
            }
            if(finance && existing==null && !setupBill)
                TemplateChoice("Reminder type",listOf("Bill","Monthly check-in"),if(checkIn) "Monthly check-in" else "Bill") {
                    monthly=it=="Monthly check-in"
                }
            key(category,checkIn) {
                RoutineTitle(displayTitle,category,allTasks,!checkIn) { text,chosen ->
                    val sleepType=SleepRole.entries.find { it.label.equals(text.trim(),true) }
                    if(sleep && sleepType!=null) role=sleepType
                    val match=titleKind(category,text)
                    if(chosen || text.isBlank() || match!=null) kind=match
                    autoTitle=chosen && sleep
                    title=if(autoTitle) "" else text
                }
            }
            if(sleep) TemplateChoice("Sleep reminder",SleepRole.entries.map {it.label},role.label) { option ->
                role=SleepRole.entries.first { it.label==option }
            }
            if(checkIn) Note("Once a month, record your balance and short-term debt. Income is optional.")
            if(finance && existing==null) CurrencyPicker(code) { code=it }
            if(checkIn && existing!=null) Note("Currency · $code")
            if(bill) NumericField(amount,"Amount ($code)",true) { amount=it }
            val timeLabel=when(category) {
                "Sleep" -> if(role==SleepRole.WAKE) "Wake-up time" else "Bedtime"
                "Nutrition" -> "Meal time"
                "Fitness" -> "Training time"
                else -> "Time"
            }
            fun pick(index:Int) {
                chooseTime(timeLabel,times.getOrNull(index)?:-1) { m ->
                    duplicate=times.filterIndexed { i,_ -> i!=index }.contains(m)
                    if(!duplicate) times=(times.filterIndexed { i,_ -> i!=index }+m).sorted().toIntArray()
                }
            }
            val choices=listOf("Daily","Selected days","Every X days")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                if(times.size<=1) Box(Modifier.weight(1f)) {
                    PickerField(timeLabel,times.firstOrNull()?.let { clock(it) }?:"Set time") {
                        pick(if(times.isEmpty()) -1 else 0)
                    }
                }
                Box(Modifier.weight(1f)) {
                    if(finance) PickerMenu("Day of month",if(monthDay==0) "Set day" else monthDay.toString(),
                        (1..31).map { it.toString() }) { monthDay=it.toInt() }
                    else PickerMenu("Repeat",choices[mode],choices) { mode=choices.indexOf(it) }
                }
            }
            if(times.size>1) times.forEachIndexed { i,m ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Entry(if(i==0) "First time" else "Additional time",clock(m)) { pick(i) } }
                    TextButton({times=times.filter { it!=m }.toIntArray()}) { Text("Remove") }
                }
            }
            if(duplicate) Note("That time is already on the schedule.")
            if(finance) {
                if(monthDay>28) if(monthDay>28) Note("Shorter months use their last day.")
                if(bill) Note("Only record payments you’ve made. Helm never transfers money.")
            } else {
                if(mode==1) DayOfWeek.values().forEach { d ->
                    val bit=1 shl (d.value-1)
                    Toggle(d.getDisplayName(TextStyle.FULL,LocalLocale.current.platformLocale),mask and bit!=0) { mask=mask xor bit }
                }
                if(mode==2) NumericField(days,"Days between reminders (2–9,999)") { days=it }
            }
            HorizontalDivider()
            if(category=="Nutrition") {
                Toggle("Meal suggestions",suggestions) { suggestions=it }
                if(suggestions) {
                    MealSettingsLink()
                }
                Toggle("Meal prep reminder",prep>0) { prep=if(it) 30 else 0 }
                if(prep>0) {
                    NumberOption("Before the meal",prep,1..720," min") { prep=it }
                    for(time in times) Caption("Prepare at "+clock((time-prep+1440)%1440)+if(time<prep) " the previous day" else "")
                }
            }
            if(category=="Fitness") {
                Toggle("Workout suggestions",workout) { workout=it }
                if(workout) {
                    Choice("Goal",goal,goals) { goal=it }
                    var preview by rememberSaveable { mutableStateOf(false) }
                    Entry("View workout",if(preview) "−" else "+") { preview=!preview }
                    if(preview) Workout(goal,titleKind(category,finalTitle)?:kind)
                }
            }
            Toggle("Repeat notifications",alerts) { alertOverride=it }
            HorizontalDivider()
            Entry(if(bill) "More" else "Schedule options",if(more) "−" else "+") { more=!more }
            if(more) {
                if(bill) {
                    NumericField(principal,"Original loan amount ($code, optional)",true) { principal=it }
                    NumericField(installments,"Total instalments (optional)") { installments=it }
                    Note(if(loanOK) "Set a total to stop reminders after the last recorded instalment." else "If entered, the loan amount must be above 0 and instalments must be between 1 and 1,200.")
                }
                if(!setupBill && !editingChange) {
                    val activeSlots=old.filter { it.incomplete==null }
                    var slotPicker by rememberSaveable { mutableStateOf(false) }
                    var moveMessage by remember { mutableStateOf("") }
                    fun move(slot:Routine) {
                        val tomorrow=LocalDate.now().plusDays(1)
                        chooseDate(c,slot.firstDate(tomorrow),tomorrow) { original ->
                            if(slot.firstDate(original)!=original) {
                                moveMessage="No reminder on that date. Choose another day."
                            } else {
                                chooseDate(c,original,LocalDate.now()) { targetDate ->
                                    chooseTime("Move reminder",slot.minute) { minute ->
                                        val target=targetDate.atTime(minute/60,minute%60)
                                        if(target<=LocalDateTime.now()) moveMessage="Choose a later date or time."
                                        else {
                                            var saved=false
                                            Delivery.run(c,committed={saved=true},finished={
                                                Handler(Looper.getMainLooper()).post {
                                                    moveMessage=if(saved) "Reminder moved."
                                                        else "Couldn’t move the reminder. Check the schedule and try again."
                                                }
                                            }) { it.moveFutureOccurrence(slot,original,target) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if(activeSlots.isNotEmpty()) Entry("Move a future reminder","›") {
                        if(activeSlots.size==1) move(activeSlots.single()) else slotPicker=true
                    }
                    if(slotPicker) AlertDialog(onDismissRequest={slotPicker=false},title={Text("Which time do you want to move?")},
                        text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())) {
                            activeSlots.sortedBy { it.minute }.forEach { slot ->
                                Entry(clock(slot.minute),"›") { slotPicker=false; move(slot) }
                            }
                        }},
                        confirmButton={TextButton({slotPicker=false}) { Text("Cancel") }})
                    if(moveMessage.isNotEmpty()) Note(moveMessage)
                }
                if(!finance) Entry("Add another time","+") { pick(-1) }
                if(alerts) {
                    NumberOption("Time between alerts",interval,1..1440," min") { intervalOverride=it }
                    NumberOption("Alerts including the first",count,2..99,"") { countOverride=it }
                }
            }
            Spacer(Modifier.height(4.dp))
            if(editingChange) {
                cancelChange?.let { cancel -> TextButton(cancel,enabled=!submitting) { Text("Cancel scheduled change") } }
            } else if(existing==null) {
                if(more || setupBill) TextButton({commit(true)},enabled=!submitting) { Text("Save and add another") }
            }
            else if(!setupBill && more) {
                editLater?.let { edit -> Entry("Schedule a change for later","›",!submitting,edit) }
                Note("Changes apply to future reminders. To move just one, open it in Today.")
                TextButton({
                    Delivery.run(c) { db ->
                        db.cancelChange(existing.group)
                        db.allTasks().filter { it.group==existing.group && !it.deleted && it.scheduledFor==null }
                            .forEach { db.retire(it) }
                    }
                    back()
                }) { Text("Delete task",color=MaterialTheme.colorScheme.error) }
            }
        }
        if(showError && issue!=null) Text(issue,Modifier.semantics { liveRegion=LiveRegionMode.Polite }.padding(vertical=4.dp),
            fontSize=14.sp,fontWeight=FontWeight.SemiBold)
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedButton(back,Modifier.weight(1f).heightIn(min=48.dp),enabled=!submitting,shape=shape,
                contentPadding=PaddingValues(horizontal=8.dp)) { Text("Cancel") }
            Button({commit(false)},Modifier.weight(1.55f).heightIn(min=48.dp),enabled=!submitting,shape=shape,
                contentPadding=PaddingValues(horizontal=8.dp)) {
                Text(if(submitting) "Saving…" else if(existing==null) "Save task" else "Save changes")
            }
        }
    }
}
