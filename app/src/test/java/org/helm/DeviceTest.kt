package org.helm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.os.SystemClock
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.time.*
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class DeviceTest {
    @Test fun launcherUsesHelmLabelAndTwoVisibleLayers() {
        val app=RuntimeEnvironment.getApplication()
        val info=app.applicationInfo
        Assert.assertEquals("Helm",info.loadLabel(app.packageManager).toString())
        val icon=info.loadIcon(app.packageManager) as android.graphics.drawable.AdaptiveIconDrawable
        Assert.assertNotNull(icon.monochrome)
        val bitmap=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
        icon.setBounds(0,0,192,192)
        icon.draw(Canvas(bitmap))
        val pixels=IntArray(192*192)
        bitmap.getPixels(pixels,0,192,0,0,192,192)
        Assert.assertTrue("The H must be visible",pixels.count { it==0xffffffff.toInt() }>300)
        Assert.assertTrue("The dark background must be visible",pixels.count { it==0xff161616.toInt() }>3000)
        Assert.assertEquals("Keep the space above the crossbar empty",
            0xff161616.toInt(),bitmap.getPixel(96,56))
        Assert.assertEquals("Keep the centre of the crossbar visible",
            0xffffffff.toInt(),bitmap.getPixel(96,96))
        val output=File("build/screens/helm-launcher.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }

    @Test
    @Config(sdk=[26])
    fun launcherAlsoLoadsOnAndroidEight() {
        val app=RuntimeEnvironment.getApplication()
        val drawable=app.applicationInfo.loadIcon(app.packageManager)
        Assert.assertTrue(drawable is android.graphics.drawable.AdaptiveIconDrawable)
    }

    @Test fun renderDayWithRealRoomData() {
        val c = RuntimeEnvironment.getApplication()
        // Keep this simulated day in the evening regardless of the build host's clock.
        val original=java.util.TimeZone.getDefault()
        val offset=Math.floorMod(18-LocalTime.now(ZoneOffset.UTC).hour+12,24)-12
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(ZoneOffset.ofHours(offset)))
        try {
            renderEvening(c)
        } finally { java.util.TimeZone.setDefault(original) }
    }

    private fun renderEvening(c:android.content.Context) {
        val today=LocalDate.now().toEpochDay()
        val finished=CountDownLatch(1)
        val now=LocalTime.now().toSecondOfDay()/60
        val examples=listOf(
            Routine("Wake up","Sleep",420,today),
            Routine("Breakfast","Nutrition",480,today),
            Routine("Evening walk","Fitness",now-2,today),
            Routine("Dinner","Nutrition",1200,today,prepMinutes=30),
            Routine("Bedtime","Sleep",1380,today)
        )
        Delivery.run(c,finished::countDown) { db ->
            for((index,r) in examples.withIndex()) {
                db.save(r)
                db.store(r.newOccurrence(today).copy(result=if(index<2) Result.DONE else null))
            }
        }
        Assert.assertTrue(finished.await(10,TimeUnit.SECONDS))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val view=controller.get().window.decorView
        fun back() {
            controller.get().onBackPressedDispatcher.onBackPressed()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        }
        with(RenderPhone(view,360,780)) {
            render("today")
            Assert.assertTrue(contains("Settings"))
            press("Done")
            render("done")
            press("Undo")
            settle()
            val checked=CountDownLatch(1)
            var reopened=false
            Delivery.run(c,checked::countDown) { db ->
                val occurrence=db.find(examples[2].id,today)
                reopened=occurrence!=null && occurrence.result==null
            }
            Assert.assertTrue(checked.await(10,TimeUnit.SECONDS))
            Assert.assertTrue("Undo reopens the same routine",reopened)
            tap(180,745)
            render("tasks")
            Assert.assertTrue(contains("Add task"))
            tap(165,162)
            val dialog=checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
            Assert.assertTrue(dialog.isShowing)
            RenderPhone(dialog.window!!.decorView,360,780).render("edit")
            (dialog as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed()
            settle()
            tap(300,745)
            render("insights")
            tap(60,745)
            tap(318,34)
            render("settings")
            tap(170,278)
            render("options")
            back()
            tap(170,495)
            render("preferences")
            tap(170,134)
            render("meal-preferences")
            back()
            tap(170,208)
            render("sleep-settings")
        }
        Assert.assertNull(Delivery.error.value)
        controller.pause().stop().destroy()
    }
}
