package org.helm

import android.content.Context
import android.os.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import java.time.*
import java.time.format.*
import kotlinx.coroutines.launch

internal fun Result.display() = when(this) {
    Result.DONE -> "Done"
    Result.SKIPPED -> "Skipped"
    Result.UNANSWERED -> "Unanswered"
    Result.UNDELIVERED -> "Not delivered"
}

@Composable internal fun Today(now:ZonedDateTime,tasks:List<Routine>,rows:List<Occurrence>,
                                select:(String)->Unit,add:()->Unit,settings:(String)->Unit,snack:SnackbarHostState) {
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val locked=LocalFinancialAccess.current.locked
    val date=now.toLocalDate()
    val day=date.toEpochDay()
    val prefs=c.options()
    val byId=tasks.filterNot { it.deleted || it.incomplete!=null }.associateBy { it.id }
    val items=rows.mapNotNull { o -> byId[o.task]?.let { it to o } }
        .filter { (_,o) -> o.date==day || o.date<day && o.result==null }
        .sortedBy { (r,o) -> o.date*1440+o.minuteOf(r) }
    val earlier=items.filter { it.second.result!=null }
    val remaining=items.filter { it.second.result==null }
    val instant=now.toInstant().toEpochMilli()
    val (due,upcoming)=remaining.partition { (r,o) -> o.sent>0 || o.dueAt(r,now.zone)<=instant }
    var expanded by rememberSaveable(day) { mutableStateOf(false) }
    fun display(r:Routine,o:Occurrence)=if(locked && r.financial) "Financial reminder" else o.label?:r.title
    fun record(r:Routine,o:Occurrence,outcome:Result) {
        var after: Occurrence? = null
        Delivery.run(c,committed={
            after?.let { recorded ->
                scope.launch {
                    snack.currentSnackbarData?.dismiss()
                    val message=if(outcome==Result.DONE) "Done" else "Skipped"
                    if(snack.showSnackbar("$message · "+r.title,"Undo",duration=SnackbarDuration.Short)==SnackbarResult.ActionPerformed) {
                        Delivery.run(c) { check(it.undoToday(o,recorded,r)) }
                    }
                }
            }
        }) { db ->
            if(db.find(o.task,o.day)==o && db.task(r.id)==r) {
                db.resolve(o,outcome,prefs.isFlexible(date))
                after=db.find(o.task,o.day)?.takeIf { it.result==outcome }
            }
        }
    }
    if(byId.isEmpty()) {
        if(tasks.any { !it.deleted }) QuietPanel("Finish setting up your tasks","Choose a time or date for each unfinished task.") {
            Primary("Review tasks") { settings("Tasks") }
        } else QuietPanel("What would you like to remember?","Choose a time. When the reminder arrives, tap Done or Skip.") {
            Primary("Add a task",click=add)
        }
        return
    }
    val access=reminderAccess()
    val limitations=deliveryLimits()
    if(access!=AlertAccess.On || limitations.any) {
        val stacked=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.25f
        @Composable fun AccessMessage(modifier:Modifier) {
            Column(modifier) {
                Text(when(access) {
                    AlertAccess.AppOff -> "Helm notifications are off"
                    AlertAccess.ChannelOff -> "Reminder alerts are off"
                    AlertAccess.On -> "Reminders may arrive late"
                },fontWeight=FontWeight.SemiBold)
                Caption(when {
                    access!=AlertAccess.On -> "Turn on alerts to get reminders. Your tasks are saved."
                    limitations.restricted -> "Android is restricting background activity."
                    else -> "Check Alarms & reminders in Android settings."
                })
            }
        }
        @Composable fun ReviewAccess() {
            TextButton({settings("Reminder access")}) { Text("Review access") }
        }
        val banner=Modifier.fillMaxWidth().background(subtle,shape).padding(12.dp)
        if(stacked) Column(banner) {
            AccessMessage(Modifier.fillMaxWidth())
            ReviewAccess()
        } else Row(banner,verticalAlignment=Alignment.CenterVertically) {
            AccessMessage(Modifier.weight(1f))
            ReviewAccess()
        }
        Spacer(Modifier.height(12.dp))
    }
    if(prefs.isFlexible(date)) Entry("Flexible mode","Settings") {settings("Reminders")}
    if(due.isNotEmpty()) {
        val (r,o)=due.first()
        val colors=MaterialTheme.colorScheme
        val locale=LocalLocale.current.platformLocale
        CompositionLocalProvider(LocalContentColor provides colors.onPrimary) {
            Column(Modifier.fillMaxWidth().background(colors.primary,panel).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("Due now",fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                    Text(clock(o.minuteOf(r)),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                }
                Text(display(r,o),Modifier.padding(top=8.dp,bottom=4.dp),fontSize=27.sp,lineHeight=31.sp,
                    letterSpacing=(-.6).sp,fontWeight=FontWeight.Bold)
                val meta=listOfNotNull(r.category,r.frequency(locale),if(o.movedDay!=null) "Rescheduled" else null,
                    if(r.payment && !locked) r.amount?.asAmount(r.currency) else null).joinToString(" · ")
                Text(meta,fontSize=13.sp,lineHeight=18.sp,color=colors.onPrimary.copy(alpha=.85f))
                Spacer(Modifier.height(16.dp))
                val main=ButtonDefaults.buttonColors(containerColor=colors.onPrimary,contentColor=colors.primary)
                if(r.financial) Button({select(o.key)},Modifier.fillMaxWidth().heightIn(min=48.dp),shape=shape,colors=main) {
                    Text(if(r.checkIn) "Open check-in" else "Review payment")
                } else FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button({record(r,o,Result.DONE)},Modifier.weight(1.4f).widthIn(min=74.dp).heightIn(min=48.dp),
                        shape=shape,colors=main,contentPadding=PaddingValues(horizontal=10.dp)) { Text("Done") }
                    for(action in listOf("Skip","Details")) {
                        OutlinedButton({if(action=="Skip") record(r,o,Result.SKIPPED) else select(o.key)},
                            Modifier.weight(1f).widthIn(min=72.dp).heightIn(min=48.dp),shape=shape,
                            colors=ButtonDefaults.outlinedButtonColors(contentColor=colors.onPrimary),
                            border=BorderStroke(1.dp,colors.onPrimary.copy(alpha=.52f)),
                            contentPadding=PaddingValues(horizontal=8.dp)) { Text(action) }
                    }
                }
            }
        }
        if(due.size>1) {
            GroupTitle("Also due")
            for((item,event) in due.drop(1))
                ItemRow(display(item,event),item.category,clock(event.minuteOf(item))) { select(event.key) }
        }
    }
    data class Slot(val r:Routine,val o:Occurrence,val time:Long,val prep:Boolean=false)
    val timeline=upcoming.map { (r,o)->Slot(r,o,o.dueAt(r,now.zone)) }.toMutableList()
    for(o in rows) {
        val r=byId[o.task] ?: continue
        val lead=r.prepMinutes ?: continue
        if(o.result!=null || o.prepSent==true || o.sent>0) continue
        val time=o.dueAt(r,now.zone)-lead*MINUTE
        if(time>instant && Instant.ofEpochMilli(time).atZone(now.zone).toLocalDate()==date)
            timeline.add(Slot(r,o,time,true))
    }
    timeline.sortBy { it.time }
    fun localMinute(time:Long)=Instant.ofEpochMilli(time).atZone(now.zone).toLocalTime().toSecondOfDay()/60
    if(due.isEmpty()) {
        val tomorrow=rows.filter { it.result==null && it.date==day+1 && it.task in byId }
            .minOfOrNull { it.minuteOf(byId.getValue(it.task)) }
        val next=timeline.firstOrNull()
        QuietPanel(if(next!=null) "Nothing due now" else "No more reminders today",
            when {
                next!=null -> "Next reminder at "+clock(localMinute(next.time))+"."
                tomorrow!=null -> "Next reminder tomorrow at "+clock(tomorrow)
                else -> ""
            })
    }
    if(timeline.isNotEmpty()) GroupTitle("Coming up")
    for((r,o,time,prep) in timeline) {
        val name=display(r,o)
        ItemRow(if(prep) "Prepare $name" else name,
            if(prep) "Meal at "+clock(o.minuteOf(r)) else if(o.movedDay!=null) "Rescheduled" else r.category,
            clock(localMinute(time)),rail=true) { select(o.key) }
    }
    if(earlier.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        val missed=earlier.count { it.second.result==Result.UNANSWERED }
        val summary=if(missed>0) "$missed missed" else earlier.size.toString()
        GroupTitle("Earlier",summary+if(expanded) "  −" else "  +",expanded) { expanded=!expanded }
        if(expanded) for((r,o) in earlier.sortedBy { it.second.result!=Result.UNANSWERED }) {
            val quick=o.result==Result.UNANSWERED && !r.financial
            ItemRow(display(r,o),o.result!!.display(),clock(o.minuteOf(r)),divider=!quick) { select(o.key) }
            if(quick) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                    TextButton({record(r,o,Result.DONE)}, Modifier.semantics {
                        contentDescription="Mark ${display(r,o)} done"
                    }) { Text("Done") }
                    TextButton({record(r,o,Result.SKIPPED)}, Modifier.semantics {
                        contentDescription="Skip ${display(r,o)}"
                    }) { Text("Skip") }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable private fun ActionRow(primary:String,secondary:String,record:(Result)->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Button({record(Result.DONE)},Modifier.weight(1f).heightIn(min=48.dp),shape=shape) { Text(primary) }
        OutlinedButton({record(Result.SKIPPED)},Modifier.weight(1f).heightIn(min=48.dp),shape=shape) { Text(secondary) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun OccurrenceSheet(r:Routine,o:Occurrence,edit:(()->Unit)?=null,close:()->Unit) {
    val c=LocalContext.current
    if(r.financial && LocalFinancialAccess.current.locked) {
        val access=LocalFinancialAccess.current
        AlertDialog(onDismissRequest=close,title={Text("Financial details")},
            confirmButton={TextButton(access.unlock) { Text("Unlock") }},
            dismissButton={TextButton(close) { Text("Cancel") }})
        return
    }
    val chooseTime=rememberTimeChooser()
    val day=LocalDate.ofEpochDay(o.date)
    val fmt=DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalLocale.current.platformLocale)
    val code=r.currency
    val initial=o.paidAmount?:r.amount
    var amount by rememberSaveable { mutableStateOf(initial?.asInput(code).orEmpty()) }
    var error by remember { mutableStateOf("") }
    var confirmErase by rememberSaveable(o.key) { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    fun erasePayment() {
        erasing=true
        error=""
        confirmPayment(c,"Remove payment amount",{
            erasing=false
            error=it
        }) {
            var erased=false
            Delivery.run(c,committed={erased=true},finished={
                Handler(Looper.getMainLooper()).post {
                    erasing=false
                    if(erased) close() else error="Couldn’t remove the amount. Reopen the payment and try again."
                }
            }) { it.erasePayment(o) }
        }
    }
    var balance by rememberSaveable { mutableStateOf(o.balance?.asInput(code).orEmpty()) }
    var borrowed by rememberSaveable { mutableStateOf(o.borrowed?.asInput(code)?:"0") }
    val plan=remember(o.key) { if(r.checkIn) c.options().getString(planKey("income",code),"").orEmpty() else "" }
    var income by rememberSaveable(o.key) { mutableStateOf(
        o.income?.asInput(code) ?: if(o.result==null) plan else "") }
    var extra by rememberSaveable(o.key) { mutableStateOf(o.extraIncome?.asInput(code).orEmpty()) }
    var addExtra by rememberSaveable(o.key) { mutableStateOf(o.extraIncome!=null) }
    var updatePlan by rememberSaveable(o.key) { mutableStateOf(false) }
    var future by rememberSaveable { mutableStateOf(false) }
    var corrected by rememberSaveable { mutableStateOf<Long?>(null) }
    val zone=ZoneId.systemDefault()
    val resolvedAt=corrected?:o.resolved?.takeIf { o.result==Result.DONE }
    fun applyResult(result:Result) {
        val current=money(balance,true,code)
        val owed=money(borrowed,code=code)
        if(r.checkIn && result==Result.DONE && (current==null || owed==null)) {
            error="Enter your balance and short-term debt. If you owe nothing, enter 0 for debt."
            return
        }
        val regular=money(income,code=code)
        val additional=money(extra,code=code)
        if(r.checkIn && result==Result.DONE) {
            if(income.isNotBlank() && regular==null || extra.isNotBlank() && additional==null) {
                error="Enter income of 0 or more. ${precisionHint(code)}"
                return
            }
            if(additional!=null && regular==null) {
                error="If you only received extra income, enter 0 for regular income."
                return
            }
        }
        val value=paidMinorUnits(amount,code)
        if(r.payment && result==Result.DONE && value==null) {
            error="Enter a payment above 0. ${precisionHint(code)}"
            return
        }
        fun commit() {
            val at=if(result==Result.DONE) resolvedAt?:System.currentTimeMillis() else System.currentTimeMillis()
            if(r.checkIn) {
                val savePlan=result==Result.DONE && updatePlan && regular!=null && regular!=money(plan,code=code)
                var saved=false
                val main=Handler(Looper.getMainLooper())
                erasing=true
                Delivery.run(c,committed={
                    if(savePlan) c.options().edit { putString(planKey("income",code),regular.asInput(code)) }
                    saved=true
                },finished={
                    main.post {
                        erasing=false
                        if(saved) close() else error="Couldn’t save the check-in. Reopen it and try again."
                    }
                }) { db ->
                    check(db.find(o.task,o.day)==o && db.task(r.id)==r)
                    db.resolve(o,result,false,at=at,balance=current,borrowed=owed,income=regular,extraIncome=additional)
                    check(db.find(o.task,o.day)?.result==result)
                }
            } else {
                Delivery.run(c) { it.resolve(o,result,c.options().isFlexible(day),value,at,current,owed,future) }
                close()
            }
        }
        if(!r.financial || (result==Result.SKIPPED && o.result!=Result.DONE)) commit()
        else if(r.checkIn) confirmPayment(c,if(result==Result.DONE) "Save check-in" else "Clear amounts and mark this cycle skipped?",{error=it},::commit)
        else confirmPayment(c, if(result==Result.DONE) "Record "+value!!.asAmount(code) else if(o.paidAmount!=null) "Mark skipped and remove the recorded amount?" else "Mark payment as skipped?",
            { error=it },::commit)
    }
    if(confirmErase && o.paidAmount!=null) {
        AlertDialog(
            onDismissRequest={confirmErase=false},
            title={Text("Remove this amount?")},
            text={Text("Helm will remove ${o.paidAmount.asAmount(code)} from your totals. The payment will still count as done. Your schedule won’t change. Older backups may still include the amount.")},
            confirmButton={TextButton({
                confirmErase=false
                erasePayment()
            }) { Text("Remove amount",color=MaterialTheme.colorScheme.error) }},
            dismissButton={TextButton({confirmErase=false}) { Text("Cancel") }}
        )
    }
    ModalBottomSheet(onDismissRequest={if(!erasing) close()},containerColor=MaterialTheme.colorScheme.surface,
        sheetState=rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal=edge).padding(bottom=24.dp)) {
            Text(o.label?:r.title,fontSize=22.sp,fontWeight=FontWeight.SemiBold)
            Note(day.format(fmt)+" · "+clock(o.minuteOf(r)))
            o.result?.let { Note(it.display()+if(o.flexible==true) " · Flexible mode" else "") }
            if(r.checkIn) {
                val start=LocalDate.ofEpochDay(o.cycleStart ?: cycleStartFor(o.day,r.monthDay))
                Caption("Cycle · "+start.format(fmt)+" – "+LocalDate.ofEpochDay(o.day).format(fmt))
                GroupTitle("Income received")
                NumericField(income,"Regular income ($code)",true) { income=it }
                if(income.isBlank()) Caption("Leave blank if unknown. Enter 0 if you received none.")
                else if(money(income,code=code)!=null && money(income,code=code)!=money(plan,code=code))
                    Toggle("Update regular income in my plan",updatePlan) { updatePlan=it }
                else if(income==plan && o.result==null) Caption("From your monthly plan")
                if(!addExtra) TextButton({addExtra=true}) { Text("+ Add extra income") }
                else {
                    NumericField(extra,"Extra income this cycle ($code)",true) { extra=it }
                    TextButton({extra="";addExtra=false}) { Text("Remove extra income") }
                    val regular=money(income,code=code)
                    val other=money(extra,code=code)
                    if(regular!=null && other!=null) Entry("Total income",(regular+other).asAmount(code),false) {}
                }
                Section("Current balance")
                NumericField(balance,"Bank balance ($code)",true,signed=true) { balance=it }
                NumericField(borrowed,"Short-term debt ($code)",true) { borrowed=it }
                val cash=money(balance,true,code)
                val owed=money(borrowed,code=code)
                if(cash!=null && owed!=null) Entry("Adjusted balance",(cash-owed).asAmount(code),false) {}
                Caption("Leave out long-term loans. Helm won’t subtract recorded bills again.")
            }
            if(r.historyOnly) {
                Note("This schedule was deleted permanently.")
                o.paidAmount?.let { Entry("Recorded payment",it.asAmount(code),false) {} }
            } else if(r.payment) {
                NumericField(amount,"Amount paid ($code)",true) { amount=it }
                if(!r.deleted && paidMinorUnits(amount,code)!=r.amount)
                    Toggle("Use this amount for future payments",future) { future=it }
                else Note("Recording a payment won’t transfer money.")
            }
            if(o.result!=null && !r.historyOnly) {
                val date=resolvedAt?.let { Instant.ofEpochMilli(it).atZone(zone) }
                Entry("Completion time",date?.let { it.format(fmt)+" · "+clock(it.hour*60+it.minute) }?:"Now") {
                    chooseDate(c,date?.toLocalDate()?:day) { chosen ->
                        chooseTime("Completion time",date?.let { it.hour*60+it.minute }?:o.minuteOf(r)) { minute ->
                            val time=chosen.atTime(minute/60,minute%60).atZone(zone)
                            if(time.toInstant()>Instant.now()) error="Choose a time in the past."
                            else { corrected=time.toInstant().toEpochMilli(); error="" }
                        }
                    }
                }
                if(corrected!=null) Note(if(r.checkIn) "Save the check-in to update the time." else if(r.payment) "Save the payment to update the time." else if(o.result==Result.DONE) "Save the new time below." else "Tap Done to save the new time.")
            }
            if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            if(!r.historyOnly && !erasing) {
                if(r.checkIn) {
                    Primary("Save check-in") { applyResult(Result.DONE) }
                    TextButton({applyResult(Result.SKIPPED)},Modifier.fillMaxWidth()) {
                        Text(if(o.result==Result.DONE) "Clear amounts and mark skipped" else "Skip this cycle")
                    }
                } else {
                    val action=when {
                        r.payment && o.paidAmount!=null -> "Save changes"
                        r.payment -> "Record payment"
                        corrected!=null && o.result==Result.DONE -> "Save time"
                        else -> "Done"
                    }
                    ActionRow(action,if(o.result==Result.DONE) "Mark skipped" else "Skip",::applyResult)
                }
            }
            if(o.paidAmount!=null) TextButton({confirmErase=true},enabled=!erasing) {
                Text(if(erasing) "Removing amount…" else "Remove payment amount",color=MaterialTheme.colorScheme.error)
            }
            if(o.result==null && r.guide!=null) {
                if(r.category=="Fitness") { Workout(r.guide,r.activityType?:titleKind(r.category,r.title)) }
                if(r.category=="Nutrition") { MealIdea(o,r) }
            }
            edit?.let { ItemRow("Edit task","Change the repeating schedule",click=it) }
            if(o.result==null) ItemRow("Move this reminder","Keep the rest of the schedule") {
                val today=LocalDate.now()
                chooseDate(c,maxOf(today,day),today) { date ->
                    chooseTime("Move reminder",o.minuteOf(r)) { minute ->
                        val target=date.atTime(minute/60,minute%60)
                        if(target<=LocalDateTime.now()) error="Choose a later date or time."
                        else {
                            Delivery.run(c) { it.reschedule(o,target) }
                            close()
                        }
                    }
                }
            }
        }
    }
}

internal fun confirmPayment(context:Context,title:String,onError:(String)->Unit,success:()->Unit) {
    if(Build.VERSION.SDK_INT<30) {
        onError("Financial features need Android 11 or later.")
        return
    }
    if(!context.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure) {
        onError("Set a screen lock in Android settings, then try again.")
        return
    }
    val allowed = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
        android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
    android.hardware.biometrics.BiometricPrompt.Builder(context)
        .setTitle(title).setAllowedAuthenticators(allowed).build()
        .authenticate(CancellationSignal(),context.mainExecutor,
            object:android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result:android.hardware.biometrics.BiometricPrompt.AuthenticationResult) {
                    success()
                }
                override fun onAuthenticationError(errorCode:Int,errString:CharSequence) { onError(errString.toString()) }
            })
}
