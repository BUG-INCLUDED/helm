package org.helm

import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w360dp-h780dp-night-xhdpi")
class SetupTest {
    @Test fun firstLaunchAndReview() {
        val c=RuntimeEnvironment.getApplication()
        val prefs=c.options()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val v=controller.get().window.decorView
        with(RenderPhone(v,360,780)) {
            render("launch")
            tap(170,630)
            render("categories")
            Assert.assertEquals(1,prefs.getInt("setup.step",0))
            val edit=prefs.edit()
            types.take(4).forEach { edit.putBoolean("setup.$it",true) }
            edit.apply()
            settle()
            tap(170,727)
            render("suggested")
            Assert.assertEquals(2,prefs.getInt("setup.step",0))
            prefs.edit().putInt("setup.step",3).apply()
            render("personalise")
            tap(170,727)
            render("review")
            Assert.assertEquals(4,prefs.getInt("setup.step",0))
            tap(170,685)
            render("active")
            Assert.assertTrue(prefs.getBoolean("introduced",false))
            val latch=CountDownLatch(1)
            var count=-1
            var drafts=-1
            Delivery.run(c,latch::countDown) {
                count=it.active().size
                drafts=it.allTasks().count { r -> r.incomplete!=null }
            }
            Assert.assertTrue(latch.await(10,TimeUnit.SECONDS))
            Assert.assertEquals(5,count)
            Assert.assertEquals(2,drafts)
        }
        controller.pause().stop().destroy()
    }
}
