package org.helm

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w360dp-h780dp-notnight-xhdpi")
class TemplatesTest {
    @Test fun renderCategoryTemplatesAndSaveSleepRole() {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val examples=listOf(
            Routine("Wind down","Sleep",1380,1,sleepRole=SleepRole.BEDTIME),
            Routine("Lunch","Nutrition",750,1,prepMinutes=30),
            Routine("Gym","Fitness",1080,1,guide="Strength"),
            Routine("Internet","Finance",600,1,payment=true,monthDay=15,amount=24900),
            Routine("Read","Other",1230,1)
        )
        var current by mutableIntStateOf(0)
        var saved:Routine?=null
        android.provider.Settings.System.putString(activity.get().contentResolver,android.provider.Settings.System.TIME_12_24,"24")
        activity.get().setContent {
            MaterialTheme(colorScheme=helmColors(false,androidx.compose.ui.graphics.Color(0xfffafafa))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(18.dp)) {
                        key(current) {
                            val r=examples[current]
                            Editor(r.category,listOf(r),null,false,{}) { draft,_,_,_-> saved=draft }
                        }
                    }
                }
            }
        }
        with(RenderPhone(activity.get().window.decorView,360,780)) {
            for((i,r) in examples.withIndex()) {
                current=i
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                render("template-"+r.category)
                if(r.category=="Fitness") Assert.assertTrue(contains("Edit workout"))
                if(i==0) press("Wake up")
                saved=null
                press("Save changes")
                val result=checkNotNull(saved)
                Assert.assertEquals(r.title,result.title)
                Assert.assertEquals(r.minute,result.minute)
                Assert.assertEquals(r.category,result.category)
                Assert.assertEquals(r.guide,result.guide)
                Assert.assertEquals(r.prepMinutes,result.prepMinutes)
                Assert.assertEquals(r.amount,result.amount)
                if(i==0) Assert.assertEquals(SleepRole.WAKE,result.sleepRole)
            }
        }
        activity.pause().stop().destroy()
    }

}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w360dp-h780dp-notnight-xhdpi")
class NewRoutineTest {
    @Test fun newRoutineAdaptsToCategoryAndKeepsTheTitle() {
        // Compose popups poll once per frame. Advance simulated frames only inside settle().
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var saved:Routine?=null
        android.provider.Settings.System.putString(activity.get().contentResolver,android.provider.Settings.System.TIME_12_24,"24")
        activity.get().setContent {
            MaterialTheme(colorScheme=helmColors(false,androidx.compose.ui.graphics.Color(0xfffafafa))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(18.dp)) {
                        Editor("Other",emptyList(),null,false,{}) { draft,_,_,_-> saved=draft }
                    }
                }
            }
        }
        with(RenderPhone(activity.get().window.decorView,360,780)) {
            settle()
            enterTitle("Start the day")
            press("Category")
            val menu=android.view.inspector.WindowInspector.getGlobalWindowViews().last()
            RenderPhone(menu,360,780).press("Sleep")
            press("Wake up")
            press("Save task")
            Assert.assertNull(saved)
            press("Set time")
            val picker=org.robolectric.shadows.ShadowDialog.getLatestDialog()
            val clock=RenderPhone(picker.window!!.decorView,360,780)
            clock.render("picker")
            clock.press("Type")
            clock.enterField(0,"07")
            clock.enterField(1,"03")
            clock.render("picker-type")
            clock.press("Scroll")
            clock.press(":15")
            clock.press("Set time")
            render("new-sleep")
            press("Save task")
            val draft=checkNotNull(saved)
            Assert.assertEquals("Start the day",draft.title)
            Assert.assertEquals(SleepRole.WAKE,draft.sleepRole)
            Assert.assertEquals(435,draft.minute)
            press("Category")
            fun popup()=RenderPhone(android.view.inspector.WindowInspector.getGlobalWindowViews().last(),360,780)
            popup().press("Nutrition")
            press("Suggestions")
            popup().press("Dinner")
            enterTitle("Dinner after training")
            render("nutrition-title")
            saved=null
            press("Save task")
            val dinner=checkNotNull(saved)
            Assert.assertEquals("Dinner after training",dinner.title)
            Assert.assertEquals("Dinner",dinner.activityType)
            Assert.assertEquals(435,dinner.minute)
            Assert.assertNull(dinner.sleepRole)
        }
        activity.pause().stop().destroy()
    }
}
