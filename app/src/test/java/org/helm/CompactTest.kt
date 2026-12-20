package org.helm

import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w320dp-h640dp-notnight-xhdpi")
class CompactTest {
    @Test fun lightSetupCanBeSkippedAndResumed() {
        val c=RuntimeEnvironment.getApplication()
        c.options().edit().putInt("setup.step",2).putBoolean("setup.Nutrition",true)
            .putBoolean("setup.Fitness",true).putBoolean("setup.Finance",true)
            .putInt("setup.time.Lunch",755).apply()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val v=controller.get().window.decorView
        with(RenderPhone(v,320,640)) {
            render("compact")
            tap(268,36)
            Assert.assertTrue(c.options().getBoolean("introduced",false))
            Assert.assertEquals(755,c.options().getInt("setup.time.Lunch",0))
            render("empty")
            tap(276,35)
            render("compactsettings")
            tap(150,560)
            render("resumed")
            Assert.assertEquals(2,c.options().getInt("setup.step",0))
        }
        controller.pause().stop().destroy()
    }
}
