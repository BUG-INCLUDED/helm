package org.helm

import android.app.NotificationManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.time.*
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlphaFlowTest {
    private val c get()=RuntimeEnvironment.getApplication()

    private fun runDelivery(block:(Records)->Unit) {
        val finished=CountDownLatch(1)
        Delivery.run(c,finished=finished::countDown,change=block)
        assertTrue(finished.await(10,TimeUnit.SECONDS))
    }

    @Test fun individualSwipeSkipsAndBatchDismissalKeepsRemindersPending() {
        val today=LocalDate.now().toEpochDay()
        val minute=LocalTime.now().toSecondOfDay()/60
        val reminders=(1..3).map { Routine("Task $it","Other",minute,today) }
        runDelivery { db -> reminders.forEach { db.save(it) } }
        val nm=c.getSystemService(NotificationManager::class.java)
        val cards=nm.activeNotifications.filter { it.id==1 }
        assertEquals(3,cards.size)
        val first=cards.first()
        nm.cancel(first.tag,1)
        first.notification.deleteIntent.send()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        var after=listOf<Occurrence>()
        runDelivery { db -> after=db.allOccurrences().filter { it.date==today } }
        assertEquals(Result.SKIPPED,after.single { it.key==first.tag }.result)
        assertEquals(2,after.count { it.result==null })
        nm.cancelAll()
        cards.drop(1).forEach { it.notification.deleteIntent.send() }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        runDelivery { db -> after=db.allOccurrences().filter { it.date==today } }
        assertEquals(2,after.count { it.result==null })
    }

    @Test fun earlierKeepsMissesSeparateFromSkipsAndFailedDelivery() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity=controller.get()
        val now=LocalDate.now().atTime(19,30).atZone(ZoneId.systemDefault())
        val day=now.toLocalDate().toEpochDay()
        val tasks=listOf(Routine("Breakfast","Nutrition",480,day),
            Routine("Read","Other",900,day),Routine("Walk","Fitness",1100,day))
        val rows=tasks.zip(listOf(Result.SKIPPED,Result.UNDELIVERED,Result.UNANSWERED)).map { (r,outcome) ->
            r.newOccurrence(day).finish(outcome,now.toInstant().toEpochMilli())
        }
        runDelivery { db ->
            tasks.forEach { db.save(it) }
            rows.forEach { db.store(it) }
        }
        var page by mutableIntStateOf(0)
        var scale by mutableFloatStateOf(1f)
        activity.setContent {
            val density=LocalDensity.current
            val colors=if(page==1) helmColors(false,Color(0xfffafafa)) else helmColors(true,Color(0xff141414))
            MaterialTheme(colorScheme=colors) {
                CompositionLocalProvider(LocalDensity provides Density(density.density,scale),
                    LocalTextStyle provides LocalTextStyle.current.copy(fontFamily=helmFont,letterSpacing=0.sp)) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                            PageHeader(listOf("Today","Reminder access","Meal preferences")[page],"",{},{},{})
                            when(page) {
                                0 -> Today(now,tasks,rows,{},{},{},remember { SnackbarHostState() })
                                1 -> SystemAccess()
                                else -> MealIdea(rows.first(),tasks.first())
                            }
                        }
                    }
                }
            }
        }
        with(RenderPhone(activity.window.decorView,360,800)) {
            settle()
            assertTrue(contains("1 missed  +"))
            press("Earlier")
            render("alpha-earlier")
            assertTrue(contains("Done"))
            assertTrue(contains("Skip"))
            press("Done")
            var recorded:Result?=null
            runDelivery { recorded=it.find(tasks.last().id,day)?.result }
            assertEquals(Result.DONE,recorded)
            scale=1.55f
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            render("alpha-earlier-large")
            scale=1f
            page=1
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            render("alpha-diagnostics")
            scale=1.55f
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            render("alpha-large")
            c.options().edit().putBoolean(REVIEW_ALLERGIES,true).apply()
            page=2
            scale=1f
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            render("alpha-allergy")
            assertTrue(contains("Check your allergies after restoring to resume meal suggestions."))
            c.options().edit().remove(REVIEW_ALLERGIES).apply()
            settle()
            assertFalse(contains("Check your allergies after restoring to resume meal suggestions."))
        }
        controller.pause().stop().destroy()
    }
}
