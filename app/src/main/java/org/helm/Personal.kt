package org.helm

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*

internal fun money(text:String,negative:Boolean=false):Long? {
    val amount=text.trim().replace(',','.')
    if(!amount.matches(Regex("""-?[0-9]{1,10}(\.[0-9]{1,2})?"""))) return null
    return amount.toBigDecimal().movePointRight(2).longValueExact().takeIf { negative || it>=0 }
}

internal val Occurrence.position:Long? get() =
    if(balance!=null && borrowed!=null && result==Result.DONE) balance-borrowed else null

internal fun monthlyBills(tasks:List<Routine>,confirmed:Map<String,Int>):Long =
    tasks.filter { it.payment && !it.deleted && it.incomplete==null &&
        (it.installments==null || (confirmed[it.id]?:0)<it.installments) }.sumOf { it.amount?:0 }

@Composable internal fun MonthlyPlan(tasks:List<Routine>) {
    val c=LocalContext.current
    val prefs=c.options()
    val db=Delivery.database(c).records()
    val counts by remember { db.paymentCounts() }.collectAsStateWithLifecycle(emptyList())
    val bills=monthlyBills(tasks,counts.associate { it.task to it.total })
    var income by rememberSaveable { mutableStateOf(prefs.getString("income","").orEmpty()) }
    var fixed by rememberSaveable { mutableStateOf(prefs.getString("expenses","").orEmpty()) }
    var target by rememberSaveable { mutableStateOf(prefs.getString("savings","").orEmpty()) }
    var status by remember { mutableStateOf("") }
    Note("Plan your month in MAD. Helm already includes scheduled bills and loan instalments.")
    NumericField(income,"Regular monthly income",true) { income=it;status="" }
    NumericField(fixed,"Other fixed expenses",true) { fixed=it;status="" }
    NumericField(target,"Savings target",true) { target=it;status="" }
    val earnings=money(income)
    val extra=money(fixed.ifBlank { "0" })
    val savings=money(target.ifBlank { "0" })
    val clear=income.isBlank() && fixed.isBlank() && target.isBlank()
    val valid=earnings!=null && extra!=null && savings!=null
    Entry("Monthly bills",bills.asMad(),false) {}
    if(earnings!=null && extra!=null && savings!=null)
        Entry("Left to spend",(earnings-extra-savings-bills).asMad(),false){}
    else if(!clear) Note("Enter your income. Use amounts of 0 or more with up to 2 decimal places.")
    Primary(if(clear) "Clear plan" else "Save plan",valid || clear) {
        confirmPayment(c,if(clear) "Clear monthly plan?" else "Save monthly plan",{status=it}) {
            prefs.edit {
                putString("income",income)
                putString("expenses",fixed)
                putString("savings",target)
            }
            status=if(clear) "Plan cleared." else "Plan saved on this phone."
        }
    }
    if(status.isNotEmpty()) Note(status)
    Note("To remove a saved plan, empty all fields and choose Clear plan.")
    Note("To track your balance, add a Finance task and choose Monthly check-in.")
}

internal data class Night(val wakeDay:Long,val elapsed:Long)

// Only a consecutive, confirmed bedtime and wake-up can form a pair. Never bridge a missed event.
internal fun nights(rows:List<Occurrence>,tasks:Map<String,Routine>):List<Night> {
    val journal=rows.filter { tasks[it.task]?.category=="Sleep" }
        .sortedBy { it.date*1440+it.minuteOf(tasks.getValue(it.task)) }
    fun role(event:Occurrence) = event.sleepRole ?: SleepRole.legacy(event.label ?: tasks[event.task]?.title)
    return journal.zipWithNext().mapNotNull { (bed,wake) ->
        if (role(bed)!=SleepRole.BEDTIME || role(wake)!=SleepRole.WAKE ||
            bed.result!=Result.DONE || wake.result!=Result.DONE ||
            bed.resolved==null || wake.resolved==null || wake.date-bed.date !in 0..1) return@mapNotNull null
        val duration=wake.resolved-bed.resolved
        if(duration !in MINUTE..(24*60*MINUTE)) null else Night(wake.date,duration)
    }
}

internal fun durationText(millis:Long):String {
    val minutes=millis/MINUTE
    return "${minutes/60} h ${minutes%60} min"
}

internal class FinancialAccess(val locked:Boolean,val unlock:()->Unit)
internal val LocalFinancialAccess=staticCompositionLocalOf { FinancialAccess(false) {} }

@Composable internal fun UnlockFinance() {
    val access=LocalFinancialAccess.current
    Entry("Financial details","Unlock",click=access.unlock)
}

@Composable internal fun privacySession(protected:Boolean,secureScreen:Boolean):FinancialAccess {
    val activity=androidx.activity.compose.LocalActivity.current as MainActivity
    var open by remember(protected) { mutableStateOf(false) }
    val lifecycle=activity.lifecycle
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
        onStopOrDispose { open=false }
    }
    DisposableEffect(protected,secureScreen) {
        val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
        if(protected || secureScreen) activity.window.addFlags(flag)
        onDispose { if(protected || secureScreen) activity.window.clearFlags(flag) }
    }
    return remember(protected,open) {
        FinancialAccess(protected && !open) {
            confirmPayment(activity,"Unlock financial details",{ Delivery.error.value=it }) {
                if(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) open=true
            }
        }
    }
}
