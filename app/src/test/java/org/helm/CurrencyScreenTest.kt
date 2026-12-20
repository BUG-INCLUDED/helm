package org.helm

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="en-rUS-w360dp-h800dp-night-xhdpi")
class CurrencyScreenTest {
    @Test fun selectingACountryKeepsTheOriginalPlanAndOverridesRegion() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity=controller.get()
        val prefs=activity.options()
        prefs.edit().putString("income","4000").putString("income.USD","1200").apply()
        prefs.initializeCurrency(emptyList(),"US")
        assertEquals("MAD",prefs.financeCurrency())
        val bill=Routine("Internet","Finance",600,1,payment=true,amount=4900,monthDay=1,currency="USD")
        prefs.stageSetupBill(bill)
        assertEquals("USD",prefs.setupBills().single().currency)
        activity.setContent {
            MaterialTheme(colorScheme=helmColors(true,Color(0xff141414))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) { MonthlyPlan(listOf(bill)) }
                }
            }
        }
        with(RenderPhone(activity.window.decorView,360,800)) {
            settle()
            assertTrue(contains("4000 MAD"))
            press("Default currency")
            with(RenderPhone(ShadowDialog.getLatestDialog().window!!.decorView,360,800)) {
                settle()
                enterField(0,"United States")
                render("currency-search")
                press("USD · "+java.util.Currency.getInstance("USD").getDisplayName(java.util.Locale.US))
            }
            render("currency-plan")
            assertTrue(contains("$49"))
            assertTrue(contains("$1,151"))
            prefs.initializeCurrency(emptyList(),"MA")
            assertEquals("USD",prefs.financeCurrency())
            assertEquals("4000",prefs.getString("income",null))
        }
        controller.pause().stop().destroy()
    }
}
