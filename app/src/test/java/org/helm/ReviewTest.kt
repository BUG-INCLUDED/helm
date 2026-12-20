package org.helm

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.time.*
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w360dp-h800dp-night-xhdpi")
class ReviewTest {
    @Test fun inspectCategoryReportsAndCheckIn() {
        val app=RuntimeEnvironment.getApplication()
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity=controller.get()
        val day=LocalDate.of(2026,3,24).toEpochDay()
        val check=Routine("Monthly check-in","Finance",600,day-60,monthDay=24)
        val tasks=listOf(
            Routine("Wake up","Sleep",420,day-60),
            Routine("Bedtime","Sleep",1416,day-60),
            Routine("Breakfast","Nutrition",480,day-60),
            Routine("Lunch","Nutrition",780,day-60),
            Routine("Dinner","Nutrition",1155,day-60,prepMinutes=30),
            Routine("Gym","Fitness",1080,day-60),
            Routine("Evening walk","Fitness",1110,day-60),
            Routine("Read","Other",1200,day-60),
            Routine("Call family","Other",900,day-60),
            Routine("Subscription","Finance",540,day-60,monthDay=5,payment=true,amount=4900,currency="USD"),
            Routine("Rent","Finance",600,day-60,monthDay=2,payment=true,amount=300000),
            Routine("Internet","Finance",600,day-60,monthDay=5,payment=true,amount=40000),
            check)
        val now=check.newOccurrence(day).copy(result=Result.DONE,balance=40000,borrowed=60000,
            income=800000,extraIncome=50000,resolved=day*1440*MINUTE+600*MINUTE)
        val db=Delivery.database(app)
        CompletableFuture.runAsync {
            db.runInTransaction(Runnable {
                val dao=db.records()
                tasks.forEach { r ->
                    dao.save(r)
                    if(r.checkIn) {
                        dao.store(now)
                        dao.store(check.newOccurrence(day-28).copy(result=Result.DONE,balance=65000,borrowed=30000))
                    } else for(i in 0..56) {
                        val d=day-i
                        val date=LocalDate.ofEpochDay(d)
                        if(r.payment && !r.includes(date)) continue
                        if(r.title=="Gym" && i%7 !in listOf(1,3)) continue
                        if((r.title=="Call family" || r.title=="Evening walk") && i%7!=2) continue
                        val missed=when(r.title) {
                            "Lunch" -> date.dayOfWeek.value<=5 && i%7 in 0..1
                            "Bedtime" -> i in listOf(2,9,21,42)
                            "Read" -> i%4==2
                            "Gym" -> i in listOf(1,17,29,36,43)
                            else -> !r.payment && i%19==4
                        }
                        val result=if(!missed) Result.DONE else if(i%3==0) Result.UNANSWERED else Result.SKIPPED
                        dao.store(r.newOccurrence(d).finish(result,(d*1440+r.minute)*MINUTE).copy(paidAmount=r.amount))
                    }
                }
            })
        }.get(15,TimeUnit.SECONDS)
        var show by mutableStateOf(false)
        var compact by mutableStateOf(false)
        var locked by mutableStateOf(false)
        var reportDay by mutableLongStateOf(day)
        activity.setContent {
            MaterialTheme(colorScheme=helmColors(true,Color(0xff141414))) {
                CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(
                    fontFamily=helmFont,letterSpacing=0.sp),LocalFinancialAccess provides FinancialAccess(locked) {}) {
                    Surface(Modifier.fillMaxSize()) {
                        if(compact) Column(Modifier.padding(20.dp)) {
                            ClockPanel("Wake-up time",435,true,{},{})
                        } else {
                            val scroll=rememberScrollState()
                            Column(Modifier.verticalScroll(scroll).padding(horizontal=20.dp,vertical=12.dp)) {
                                Insights(tasks,reportDay,scroll)
                            }
                            if(show) OccurrenceSheet(check,now) { show=false }
                        }
                    }
                }
            }
        }
        with(RenderPhone(activity.window.decorView,360,800)) {
            render("report-overview")
            for(cat in types) {
                press(cat)
                render("report-"+cat)
                if(cat=="Finance") {
                    Assert.assertTrue(contains("−200 MAD") || contains("-200 MAD"))
                    Assert.assertTrue(contains("Currency · MAD"))
                    Assert.assertTrue(contains("3400 MAD"))
                    Assert.assertTrue(contains("40%"))
                    locked=true
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    settle()
                    Assert.assertFalse(contains("40%"))
                    locked=false
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    settle()
                    reportDay=LocalDate.ofEpochDay(day).plusMonths(1).toEpochDay()
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    settle()
                    Assert.assertTrue(contains("No check-in"))
                    Assert.assertFalse(contains("Add a monthly check-in under Tasks to track balances."))
                    Assert.assertFalse(contains("40%"))
                    reportDay=day
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    settle()
                }
                activity.onBackPressedDispatcher.onBackPressed()
                settle()
            }
            press("History")
            render("report-history")
            show=true
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            settle()
            val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()
            RenderPhone(dialog.window!!.decorView,360,800).render("monthly")
            show=false
            compact=true
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            render("clock-12")
        }
        controller.pause().stop().destroy()
    }
}
